package com.goodlifecoder.groupware.employee;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * EmployeeQueryPort → Eureka hr-service. 공통 Builder가 사용자의 검증된 원본 Bearer와
 * 연결·읽기 3초 제한을 적용하며 HR은 전달받은 JWT의 tenant_id로 직원을 제한한다.
 * 확인 필요(hr-service 코드 미확인, 12-02 서버 요청 명세서 기준).
 * HR 답변으로 확인(status 생략 = 재직+휴직). 목록·상세·ID 일괄 조회는 HR 구현 예정이다.
 * 페이지는 content/page/size/totalElements/totalPages, ids 응답은 배열 또는 content로 가정한다.
 */
@Component
@ConditionalOnProperty(name = "payroll.employee.source", havingValue = "hr", matchIfMissing = true)
public class HrEmployeeAdapter implements EmployeeQueryPort {
  static final String BASE_URL = "http://hr-service";
  private final HrEmployees client;
  private final JsonMapper json = JsonMapper.builder()
      .disable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  public HrEmployeeAdapter(@Qualifier("serviceRestClientBuilder") RestClient.Builder builder) {
    client = HttpServiceProxyFactory.builderFor(
        RestClientAdapter.create(builder.clone().baseUrl(BASE_URL).build()))
        .build().createClient(HrEmployees.class);
  }

  /** 화면 필터와 페이지를 HR에 전달한다. 급여 회사는 전달되는 JWT에서 HR이 읽는다. */
  @Override
  public Page list(UUID tenant, Filter filter, int page, int size) {
    return search(filter, page, size, null);
  }

  /** 기본 목록은 상태를 생략하고, 한 상태만 조회할 때는 해당 값 하나를 HR에 보낸다. */
  Page search(Filter filter, int page, int size, EmployeeStatus status) {
    var result = call(() -> client.list(status == null ? null : status.name(), filter.departmentId(),
        filter.employmentTypeCode(), filter.keyword(), page, size), false);
    if (result.content() == null) throw unavailable();
    return new Page(result.content().stream()
        .filter(row -> status == null ? "ACTIVE".equals(row.status()) || "ON_LEAVE".equals(row.status())
            : status.name().equals(row.status())).toList(),
        result.totalElements(), result.totalPages());
  }

  /** HR 상세의 404는 토큰 회사에서 직원을 찾지 못한 것으로 전달한다. */
  @Override
  public Optional<Employee> findById(UUID tenant, long id) {
    return Optional.ofNullable(call(() -> client.detail(id), true));
  }

  /** ids 조회 응답에서 직원 목록을 꺼내 일괄 저장의 존재 검사에 전달한다. */
  @Override
  public List<Employee> findByIds(UUID tenant, List<Long> ids) {
    String values = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
    JsonNode response = call(() -> client.byIds(values), true);
    if (response == null) return List.of();
    JsonNode rows = response.isArray() ? response : response.path("content");
    if (!rows.isArray()) throw unavailable();
    try {
      return json.readerForListOf(Employee.class).readValue(rows);
    } catch (JacksonException exception) {
      throw unavailable();
    }
  }

  /** HR 본문·주소가 담긴 예외를 보관하지 않고 화면용 오류만 내보낸다. */
  private <T> T call(Supplier<T> request, boolean missingAllowed) {
    try {
      T response = request.get();
      if (response == null) throw unavailable();
      return response;
    } catch (RestClientResponseException exception) {
      int status = exception.getStatusCode().value();
      if (status == 404 && missingAllowed) return null;
      if (status == 401 || status == 403) {
        throw problem(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "직원 정보를 조회할 권한이 없습니다.");
      }
      throw unavailable();
    } catch (RestClientException exception) {
      throw unavailable();
    }
  }

  private ErrorResponseException unavailable() {
    return problem(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
        "직원 정보 서비스에 연결할 수 없습니다. 잠시 후 다시 시도하세요.");
  }

  private ErrorResponseException problem(HttpStatus status, String code, String detail) {
    var body = ProblemDetail.forStatusAndDetail(status, detail);
    body.setProperty("code", code);
    return new ErrorResponseException(status, body, null);
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record HrPage(List<Employee> content, int page, int size, long totalElements, int totalPages) {}

  enum EmployeeStatus { ACTIVE, ON_LEAVE, RESIGNED }

  @HttpExchange("/internal/hr/employees")
  interface HrEmployees {
    @GetExchange
    HrPage list(@RequestParam(required = false) String status, @RequestParam(required = false) Long departmentId,
        @RequestParam(required = false) String employmentTypeCode,
        @RequestParam(required = false) String keyword, @RequestParam int page, @RequestParam int size);

    @GetExchange("/{id}")
    Employee detail(@PathVariable long id);

    @GetExchange
    JsonNode byIds(@RequestParam String ids);
  }
}

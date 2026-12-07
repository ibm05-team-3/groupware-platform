package com.goodlifecoder.groupware.employee;

import java.time.LocalDate;
import java.util.ArrayList;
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

/**
 * EmployeeQueryPort → Eureka hr-service. 공통 Builder가 사용자의 검증된 원본 Bearer와
 * 연결·읽기 3초 제한을 적용하며 HR은 전달받은 JWT의 tenant_id로 직원을 제한한다.
 * 확정 계약에 따라 목록과 ids 조회는 모두 페이지 객체를 받고, 상태 생략 시 재직·휴직을 조회한다.
 */
@Component
@ConditionalOnProperty(name = "payroll.employee.source", havingValue = "hr", matchIfMissing = true)
public class HrEmployeeAdapter implements EmployeeQueryPort {
  static final String BASE_URL = "http://hr-service";
  private final HrEmployees client;

  public HrEmployeeAdapter(@Qualifier("serviceRestClientBuilder") RestClient.Builder builder) {
    client = HttpServiceProxyFactory.builderFor(
        RestClientAdapter.create(builder.clone().baseUrl(BASE_URL).build()))
        .build().createClient(HrEmployees.class);
  }

  /** 화면 필터와 페이지를 HR에 전달한다. 급여 회사는 전달되는 JWT에서 HR이 읽는다. */
  @Override
  public Page list(UUID tenant, Filter filter, int page, int size) {
    var status = filter.status();
    return requireContent(call(() -> client.list(status == null ? null : status.name(), filter.departmentId(),
        filter.employmentTypeCode(), filter.keyword(), Math.max(page, 0), Math.clamp(size, 1, MAX_REQUEST_SIZE)), false));
  }

  /** HR 상세의 404는 토큰 회사에서 직원을 찾지 못한 것으로 전달한다. */
  @Override
  public Optional<Employee> findById(UUID tenant, long id) {
    return Optional.ofNullable(call(() -> client.detail(id), true));
  }

  /** HR은 전달받은 사용자 토큰에서 회사·sub를 읽는다. 404는 미연결, 나머지 HR 실패는 503이다. */
  @Override
  public Optional<Employee> findMe(UUID tenant, String subject) {
    try {
      return Optional.ofNullable(call(client::me, true));
    } catch (ErrorResponseException failure) {
      throw unavailable();
    }
  }

  /** 날짜 조회는 상태 필터 없이 첫 페이지부터 끝까지 읽어 정산 대상 선정에 전달한다. */
  @Override
  public List<Employee> findOnDate(UUID tenant, LocalDate date) {
    var employees = new ArrayList<Employee>();
    int page = 0;
    Page result;
    do {
      int requestedPage = page++;
      result = requireContent(call(() -> client.onDate(date.toString(), requestedPage, MAX_REQUEST_SIZE), false));
      employees.addAll(result.content());
    } while (page < result.totalPages());
    return List.copyOf(employees);
  }

  /** 최대 200개씩 ids를 보내고 페이지의 직원만 합친다. HR에 없는 ID는 결과에 포함되지 않는다. */
  @Override
  public List<Employee> findByIds(UUID tenant, List<Long> ids) {
    var employees = new ArrayList<Employee>();
    for (int from = 0; from < ids.size(); from += MAX_REQUEST_SIZE) {
      String values = ids.subList(from, Math.min(from + MAX_REQUEST_SIZE, ids.size())).stream()
          .map(String::valueOf).collect(Collectors.joining(","));
      employees.addAll(requireContent(call(() -> client.byIds(values), false)).content());
    }
    return List.copyOf(employees);
  }

  private Page requireContent(Page page) {
    if (page.content() == null) throw unavailable();
    return page;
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

  @HttpExchange("/internal/hr/employees")
  interface HrEmployees {
    @GetExchange
    Page list(@RequestParam(required = false) String status, @RequestParam(required = false) Long departmentId,
        @RequestParam(required = false) String employmentTypeCode,
        @RequestParam(required = false) String keyword, @RequestParam int page, @RequestParam int size);

    @GetExchange("/{id}")
    Employee detail(@PathVariable long id);

    @GetExchange("/me")
    Employee me();

    @GetExchange
    Page byIds(@RequestParam String ids);

    @GetExchange
    Page onDate(@RequestParam String date, @RequestParam int page, @RequestParam int size);
  }
}

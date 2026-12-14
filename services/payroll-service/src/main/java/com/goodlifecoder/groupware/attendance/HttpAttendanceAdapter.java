package com.goodlifecoder.groupware.attendance;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/**
 * [클래스] HttpAttendanceAdapter — 정산 근태 가져오기 → Eureka 근태 서비스의 기간 조회.
 * 공통 Builder가 원본 Authorization을 전달하고 연결·읽기를 각각 3초로 제한한다.
 */
@Component
@ConditionalOnProperty(name = "payroll.attendance.source", havingValue = "http", matchIfMissing = true)
public class HttpAttendanceAdapter implements AttendanceQueryPort {
  private static final int MAX_REQUEST_SIZE = 200;
  private final AttendanceSummaries client;

  public HttpAttendanceAdapter(@Qualifier("serviceRestClientBuilder") RestClient.Builder builder) {
    client = HttpServiceProxyFactory.builderFor(
        RestClientAdapter.create(builder.clone().baseUrl("http://attendance-service").build()))
        .build().createClient(AttendanceSummaries.class);
  }

  /** 직원 ID를 최대 200개씩 보내 기간 합계를 합친다. 한 묶음이라도 실패하면 일부 결과를 반환하지 않는다. */
  @Override
  public Map<Long, Summary> periodSummaries(LocalDate from, LocalDate to, List<Long> employeeIds) {
    var summaries = new HashMap<Long, Summary>();
    for (int offset = 0; offset < employeeIds.size(); offset += MAX_REQUEST_SIZE) {
      var batch = employeeIds.subList(offset, Math.min(offset + MAX_REQUEST_SIZE, employeeIds.size()));
      String ids = batch.stream().map(String::valueOf).collect(Collectors.joining(","));
      for (var summary : request(from, to, ids)) {
        // 1) 현재 묶음에서 요청한 직원의 합계만 정산에 전달한다.
        if (summary != null && batch.contains(summary.employeeId())) {
          if (summary.workDays() == null || summary.workHours() == null
              || summary.overtimeHours() == null || summary.holidayHours() == null) throw unavailable();
          if (summaries.putIfAbsent(summary.employeeId(), summary) != null) throw unavailable();
        }
      }
    }
    return Map.copyOf(summaries);
  }

  /** API 오류를 급여용 문구로 바꾸고 근태 응답 본문이나 주소는 전달하지 않는다. */
  private List<Summary> request(LocalDate from, LocalDate to, String ids) {
    try {
      var result = client.period(from.toString(), to.toString(), ids);
      if (result == null) throw unavailable();
      return result;
    } catch (RestClientResponseException failure) {
      throw switch (failure.getStatusCode().value()) {
        case 400 -> problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "근태 조회 기간과 대상 직원을 확인해 주세요.");
        case 401, 403 -> problem(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "근태 정보를 조회할 권한이 없습니다.");
        default -> unavailable();
      };
    } catch (RestClientException | IllegalStateException failure) {
      // RestClient 연결·시간 초과 또는 Eureka에서 선택할 인스턴스가 없는 경우.
      throw unavailable();
    }
  }

  private ErrorResponseException unavailable() {
    return problem(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
        "근태 정보를 불러오지 못했어요. 엑셀이나 직접 입력을 써 주세요");
  }

  private ErrorResponseException problem(HttpStatus status, String code, String detail) {
    var body = ProblemDetail.forStatusAndDetail(status, detail);
    body.setProperty("code", code);
    return new ErrorResponseException(status, body, null);
  }

  @HttpExchange("/internal/attendance")
  interface AttendanceSummaries {
    @GetExchange("/period-summaries")
    List<Summary> period(@RequestParam String from, @RequestParam String to, @RequestParam String employeeIds);
  }
}

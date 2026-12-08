package com.goodlifecoder.groupware.attendance;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.goodlifecoder.groupware.common.config.RestClientConfig;
import com.goodlifecoder.groupware.security.TenantJwtAuthenticationConverter;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.client.RestClient;

/** 공통 Builder와 MockRestServiceServer로 GP-108 기간 조회의 요청과 오류를 검증한다. */
class HttpAttendanceAdapterTest {
  private static final String PATH = "http://attendance-service/internal/attendance/period-summaries";
  private static final LocalDate FROM = LocalDate.of(2026, 11, 16);
  private static final LocalDate TO = LocalDate.of(2026, 12, 15);
  private final ApplicationContextRunner context = new ApplicationContextRunner()
      .withUserConfiguration(RestClientConfig.class);

  @AfterEach
  void clearAuthentication() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void forwardsDatesAndUserTokenInBatchesAndReadsOnlyRequestedFields() {
    var now = Instant.now();
    var jwt = Jwt.withTokenValue("original-user-jwt").header("alg", "ES256").subject("member")
        .issuedAt(now).expiresAt(now.plusSeconds(60)).claim("context", "tenant")
        .claim("tenant_id", "11111111-1111-1111-1111-111111111111").claim("permissions", List.of()).build();
    SecurityContextHolder.getContext().setAuthentication(new TenantJwtAuthenticationConverter().convert(jwt));
    var ids = LongStream.rangeClosed(1, 201).boxed().toList();
    var firstBatch = ids.subList(0, 200).stream().map(String::valueOf).collect(Collectors.joining(","));

    context.run(app -> {
      var builder = app.getBean("serviceRestClientBuilder", RestClient.Builder.class).clone();
      var factory = ReflectionTestUtils.getField(builder, "requestFactory");
      assertThat(ReflectionTestUtils.getField(factory, "connectTimeout")).isEqualTo(3000);
      assertThat(ReflectionTestUtils.getField(factory, "readTimeout")).isEqualTo(3000);
      var server = MockRestServiceServer.bindTo(builder).build();
      expectBatch(server, firstBatch);
      server.expect(requestTo(startsWith(PATH + "?"))).andExpect(method(HttpMethod.GET))
          .andExpect(queryParam("from", FROM.toString())).andExpect(queryParam("to", TO.toString()))
          .andExpect(header("Authorization", "Bearer original-user-jwt"))
          .andExpect(queryParam("employeeIds", "201"))
          .andRespond(withSuccess("""
              [{"employeeId":201,"workDays":1,"workHours":8.00,"overtimeHours":0.00,"holidayHours":0.00}]
              """, MediaType.APPLICATION_JSON));
      var adapter = new HttpAttendanceAdapter(builder);
      var result = adapter.periodSummaries(FROM, TO, ids);
      assertThat(result).containsOnlyKeys(1L, 201L);
      var summary = result.get(1L);
      assertThat(summary.workDays()).isEqualByComparingTo("21");
      assertThat(summary.workHours()).isEqualByComparingTo("168.00");
      assertThat(summary.overtimeHours()).isEqualByComparingTo("10.50");
      assertThat(summary.holidayHours()).isEqualByComparingTo("2.00");
      assertThat(adapter.periodSummaries(FROM, TO, List.of())).isEmpty();
      server.verify();
    });
  }

  @Test
  void mapsRemoteErrorsWithoutExposingUpstreamBodyOrAddress() {
    context.run(app -> {
      var builder = app.getBean("serviceRestClientBuilder", RestClient.Builder.class).clone();
      var server = MockRestServiceServer.bindTo(builder).build();
      for (var status : List.of(HttpStatus.BAD_REQUEST, HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN,
          HttpStatus.BAD_GATEWAY)) {
        server.expect(requestTo(startsWith(PATH + "?"))).andRespond(withStatus(status).body("remote body"));
      }
      server.expect(requestTo(startsWith(PATH + "?"))).andRespond(withException(new ConnectException("remote body")));
      server.expect(requestTo(startsWith(PATH + "?"))).andRespond(withException(new SocketTimeoutException("remote body")));
      var adapter = new HttpAttendanceAdapter(builder);
      assertError(adapter, HttpStatus.BAD_REQUEST, "VALIDATION_FAILED");
      assertError(adapter, HttpStatus.FORBIDDEN, "ACCESS_DENIED");
      assertError(adapter, HttpStatus.FORBIDDEN, "ACCESS_DENIED");
      for (int failure = 0; failure < 3; failure++) {
        assertError(adapter, HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
      }
      server.verify();
    });
  }

  private void expectBatch(MockRestServiceServer server, String ids) {
    server.expect(requestTo(startsWith(PATH + "?"))).andExpect(method(HttpMethod.GET))
        .andExpect(request -> assertThat(request.getURI().getQuery().split("&")).contains("employeeIds=" + ids))
        .andExpect(queryParam("from", FROM.toString())).andExpect(queryParam("to", TO.toString()))
        .andExpect(header("Authorization", "Bearer original-user-jwt"))
        .andRespond(withSuccess("""
            [{"employeeId":1,"workDays":21,"workHours":168.00,"overtimeHours":10.50,"holidayHours":2.00,
              "nightHours":20,"unknownField":true},
             {"employeeId":999,"workDays":10,"workHours":80.00,"overtimeHours":0,"holidayHours":0}]
            """, MediaType.APPLICATION_JSON));
  }

  private void assertError(HttpAttendanceAdapter adapter, HttpStatus status, String code) {
    assertThatThrownBy(() -> adapter.periodSummaries(FROM, TO, List.of(1L)))
        .isInstanceOfSatisfying(ErrorResponseException.class, failure -> {
          assertThat(failure.getStatusCode()).isEqualTo(status);
          assertThat(failure.getBody().getProperties()).containsEntry("code", code);
          assertThat(failure.getBody().getDetail()).doesNotContain("remote body", PATH);
          assertThat(failure.getCause()).isNull();
        });
  }
}

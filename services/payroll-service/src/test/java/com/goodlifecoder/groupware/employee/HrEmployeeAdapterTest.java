package com.goodlifecoder.groupware.employee;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.goodlifecoder.groupware.common.config.RestClientConfig;
import com.goodlifecoder.groupware.security.TenantJwtAuthenticationConverter;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.client.RestClient;

/** 공통 RestClient Builder로 실제 요청을 만든 뒤 HR 대역에서 계약·오류 매핑을 확인한다. */
class HrEmployeeAdapterTest {
  private static final String PATH = HrEmployeeAdapter.BASE_URL + "/internal/hr/employees";
  private final ApplicationContextRunner context = new ApplicationContextRunner()
      .withUserConfiguration(RestClientConfig.class);

  @AfterEach
  void clearAuthentication() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void forwardsOriginalTokenAndFiltersAndReadsNullableUnknownFields() {
    var tenant = LocalEmployeeAdapter.TEST_TENANT;
    Instant now = Instant.now();
    var jwt = Jwt.withTokenValue("original-user-jwt").header("alg", "ES256").subject("member")
        .issuedAt(now).expiresAt(now.plusSeconds(60)).claim("context", "tenant")
        .claim("tenant_id", tenant.toString()).claim("permissions", List.of("hr:listEmployeeSummaries")).build();
    SecurityContextHolder.getContext().setAuthentication(new TenantJwtAuthenticationConverter().convert(jwt));

    context.run(app -> {
      var builder = app.getBean("serviceRestClientBuilder", RestClient.Builder.class).clone();
      var server = MockRestServiceServer.bindTo(builder).build();
      server.expect(requestTo(org.hamcrest.Matchers.startsWith(PATH + "?")))
          .andExpect(header("Authorization", "Bearer original-user-jwt"))
          .andExpect(request -> assertThat(request.getURI().getRawQuery()).doesNotContain("status="))
          .andExpect(queryParam("departmentId", "10")).andExpect(queryParam("employmentTypeCode", "REGULAR"))
          .andExpect(queryParam("keyword", "E100")).andExpect(queryParam("page", "1")).andExpect(queryParam("size", "20"))
          .andRespond(withSuccess("""
              {"content":[{"id":1001,"status":"ACTIVE","futureField":true}], "page":1,"size":20,
               "totalElements":21,"totalPages":2,"unknown":4}
              """, MediaType.APPLICATION_JSON));
      server.expect(requestTo(PATH + "/1006")).andRespond(withSuccess(
          "{\"id\":1006,\"status\":\"RESIGNED\",\"extra\":true}", MediaType.APPLICATION_JSON));
      server.expect(requestTo(org.hamcrest.Matchers.startsWith(PATH + "?ids="))).andRespond(withSuccess(
          "{\"content\":[{\"id\":1001,\"status\":\"ACTIVE\"}]}", MediaType.APPLICATION_JSON));
      server.expect(requestTo(org.hamcrest.Matchers.startsWith(PATH + "?")))
          .andExpect(queryParamList("status", org.hamcrest.Matchers.contains("ON_LEAVE")))
          .andRespond(withSuccess("""
              {"content":[{"id":1005,"status":"ON_LEAVE"}],"page":0,"size":20,"totalElements":1,"totalPages":1}
              """, MediaType.APPLICATION_JSON));
      var adapter = new HrEmployeeAdapter(builder);
      var page = adapter.list(tenant, new EmployeeQueryPort.Filter(10L, "REGULAR", "E100"), 1, 20);
      assertThat(page.totalElements()).isEqualTo(21);
      assertThat(page.totalPages()).isEqualTo(2);
      assertThat(page.content()).singleElement().satisfies(employee -> assertThat(employee.name()).isNull());
      assertThat(adapter.findById(tenant, 1006)).get().satisfies(employee ->
          assertThat(employee.departmentName()).isNull());
      assertThat(adapter.findByIds(tenant, List.of(1001L, 9999L)))
          .extracting(EmployeeQueryPort.Employee::id).containsExactly(1001L);
      assertThat(adapter.search(new EmployeeQueryPort.Filter(null, null, null), 0, 20,
          HrEmployeeAdapter.EmployeeStatus.ON_LEAVE).content())
          .extracting(EmployeeQueryPort.Employee::id).containsExactly(1005L);
      server.verify();
    });
  }

  @Test
  void mapsStatusWithoutReadingBodyAndAppliesThreeSecondTimeouts() {
    var tenant = LocalEmployeeAdapter.TEST_TENANT;
    context.run(app -> {
      var builder = app.getBean("serviceRestClientBuilder", RestClient.Builder.class).clone();
      var factory = ReflectionTestUtils.getField(builder, "requestFactory");
      assertThat(ReflectionTestUtils.getField(factory, "connectTimeout")).isEqualTo(3000);
      assertThat(ReflectionTestUtils.getField(factory, "readTimeout")).isEqualTo(3000);
      var server = MockRestServiceServer.bindTo(builder).build();
      for (HttpStatus status : List.of(HttpStatus.NOT_FOUND, HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN,
          HttpStatus.INTERNAL_SERVER_ERROR)) {
        server.expect(requestTo(PATH + "/1")).andRespond(withStatus(status).body("remote body"));
      }
      server.expect(requestTo(PATH + "/1")).andRespond(withException(new SocketTimeoutException("timeout")));
      var adapter = new HrEmployeeAdapter(builder);
      assertThat(adapter.findById(tenant, 1)).isEmpty();
      for (String code : List.of("ACCESS_DENIED", "ACCESS_DENIED", "SERVICE_UNAVAILABLE", "SERVICE_UNAVAILABLE")) {
        assertThatThrownBy(() -> adapter.findById(tenant, 1)).isInstanceOfSatisfying(ErrorResponseException.class,
            failure -> {
              assertThat(failure.getBody().getProperties()).containsEntry("code", code);
              assertThat(failure.getMessage()).doesNotContain("remote body", PATH);
              assertThat(failure.getCause()).isNull();
            });
      }
      server.verify();
    });
  }

  @Test
  void localAdapterRequiresLocalProfileAndSupportsTenantFilters() {
    var local = new LocalEmployeeAdapter();
    var filter = new EmployeeQueryPort.Filter(10L, "REGULAR", "E100");
    assertThat(local.list(LocalEmployeeAdapter.TEST_TENANT, filter, 1, 1).content())
        .extracting(EmployeeQueryPort.Employee::id).containsExactly(1005L);
    assertThat(local.list(java.util.UUID.randomUUID(), filter, 0, 20).content()).isEmpty();
    assertThat(local.findById(LocalEmployeeAdapter.TEST_TENANT, 1006)).isPresent();
    var runner = context.withUserConfiguration(HrEmployeeAdapter.class, LocalEmployeeAdapter.class);
    runner.run(app -> assertThat(app).hasSingleBean(HrEmployeeAdapter.class));
    runner.withPropertyValues("payroll.employee.source=local", "spring.profiles.active=production")
        .run(app -> assertThat(app).doesNotHaveBean(EmployeeQueryPort.class));
    runner.withPropertyValues("payroll.employee.source=local", "spring.profiles.active=local")
        .run(app -> assertThat(app).hasSingleBean(LocalEmployeeAdapter.class));
  }
}

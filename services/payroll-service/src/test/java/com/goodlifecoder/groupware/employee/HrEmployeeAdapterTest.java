package com.goodlifecoder.groupware.employee;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.goodlifecoder.groupware.assignment.AssignmentRepository;
import com.goodlifecoder.groupware.assignment.AssignmentService;
import com.goodlifecoder.groupware.common.config.RestClientConfig;
import com.goodlifecoder.groupware.security.TenantJwtAuthenticationConverter;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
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
          .andExpect(queryParam("departmentId", "10")).andExpect(queryParam("employmentTypeCode", "20"))
          .andExpect(queryParam("keyword", "E100")).andExpect(queryParam("page", "1")).andExpect(queryParam("size", "20"))
          .andRespond(withSuccess("""
              {"content":[{"id":1001,"status":"ACTIVE","futureField":true}], "page":1,"size":20,
               "totalElements":21,"totalPages":2,"unknown":4}
              """, MediaType.APPLICATION_JSON));
      server.expect(requestTo(PATH + "/1006")).andRespond(withSuccess(
          "{\"id\":1006,\"status\":\"RESIGNED\",\"extra\":true}", MediaType.APPLICATION_JSON));
      server.expect(requestTo(org.hamcrest.Matchers.startsWith(PATH + "?ids="))).andRespond(withSuccess(
          "{\"content\":[{\"id\":1001,\"status\":\"ACTIVE\"}],\"page\":0,\"size\":1,\"totalElements\":1,\"totalPages\":1}",
          MediaType.APPLICATION_JSON));
      server.expect(requestTo(org.hamcrest.Matchers.startsWith(PATH + "?")))
          .andExpect(queryParamList("status", org.hamcrest.Matchers.contains("ON_LEAVE")))
          .andExpect(queryParam("size", "200"))
          .andRespond(withSuccess("""
              {"content":[{"id":1005,"status":"ON_LEAVE"}],"page":0,"size":20,"totalElements":1,"totalPages":1}
              """, MediaType.APPLICATION_JSON));
      var adapter = new HrEmployeeAdapter(builder);
      var page = adapter.list(tenant, new EmployeeQueryPort.Filter(10L, "20", "E100"), 1, 20);
      assertThat(page.page()).isEqualTo(1);
      assertThat(page.size()).isEqualTo(20);
      assertThat(page.totalElements()).isEqualTo(21);
      assertThat(page.totalPages()).isEqualTo(2);
      assertThat(page.content()).singleElement().satisfies(employee -> assertThat(employee.name()).isNull());
      assertThat(adapter.findById(tenant, 1006)).contains(new EmployeeQueryPort.Employee(
          1006, null, null, null, "RESIGNED", null, null, null, null, null, null, null, null, null));
      assertThat(adapter.findByIds(tenant, List.of(1001L, 9999L)))
          .extracting(EmployeeQueryPort.Employee::id).containsExactly(1001L);
      assertThat(adapter.list(tenant, new EmployeeQueryPort.Filter(null, null, null,
          EmployeeQueryPort.EmployeeStatus.ON_LEAVE), 0, 201).content())
          .extracting(EmployeeQueryPort.Employee::id).containsExactly(1005L);
      server.verify();
    });
  }

  @Test
  void splits201IdsAndCombinesPagesIncludingResignedEmployees() {
    var ids = LongStream.rangeClosed(1, 201).boxed().toList();
    var firstBatch = ids.subList(0, 200).stream().map(String::valueOf).collect(Collectors.joining(","));
    context.run(app -> {
      var builder = app.getBean("serviceRestClientBuilder", RestClient.Builder.class).clone();
      var server = MockRestServiceServer.bindTo(builder).build();
      server.expect(request -> assertThat(request.getURI().getQuery()).isEqualTo("ids=" + firstBatch))
          .andRespond(withSuccess("""
              {"content":[{"id":2,"status":"ACTIVE"}],"page":0,"size":1,"totalElements":1,"totalPages":1}
              """, MediaType.APPLICATION_JSON));
      server.expect(requestTo(PATH + "?ids=201")).andRespond(withSuccess("""
          {"content":[{"id":201,"status":"RESIGNED"}],"page":0,"size":1,"totalElements":1,"totalPages":1}
          """, MediaType.APPLICATION_JSON));
      var adapter = new HrEmployeeAdapter(builder);
      assertThat(adapter.findByIds(LocalEmployeeAdapter.TEST_TENANT, ids))
          .extracting(EmployeeQueryPort.Employee::id).containsExactly(2L, 201L);
      assertThat(adapter.findByIds(LocalEmployeeAdapter.TEST_TENANT, List.of())).isEmpty();
      server.verify();
    });
  }

  @Test
  void readsAllDatePagesWithoutStatusFilterAndKeepsOnLeave() {
    context.run(app -> {
      var builder = app.getBean("serviceRestClientBuilder", RestClient.Builder.class).clone();
      var server = MockRestServiceServer.bindTo(builder).build();
      for (int page = 0; page < 2; page++) {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(PATH + "?")))
            .andExpect(queryParam("date", "2026-12-01")).andExpect(queryParam("page", String.valueOf(page)))
            .andExpect(queryParam("size", "200"))
            .andExpect(request -> assertThat(request.getURI().getQuery()).doesNotContain("status"))
            .andRespond(withSuccess("""
                {"content":[{"id":%d,"status":"ON_LEAVE","onLeave":true}],"page":%d,
                 "size":200,"totalElements":201,"totalPages":2}
                """.formatted(1001 + page, page), MediaType.APPLICATION_JSON));
      }
      var employees = new HrEmployeeAdapter(builder).findOnDate(LocalEmployeeAdapter.TEST_TENANT,
          java.time.LocalDate.of(2026, 12, 1));
      assertThat(employees).extracting(EmployeeQueryPort.Employee::id).containsExactly(1001L, 1002L);
      assertThat(employees).allMatch(employee -> Boolean.TRUE.equals(employee.onLeave()));
      server.verify();
    });
  }

  @Test
  void resolvesMyEmployeeFromTheForwardedTokenAndHandlesHrFailures() {
    var tenant = LocalEmployeeAdapter.TEST_TENANT;
    var sub = "33333333-3333-3333-3333-333333333333";
    Instant now = Instant.now();
    var jwt = Jwt.withTokenValue("original-user-jwt").header("alg", "ES256").subject(sub)
        .issuedAt(now).expiresAt(now.plusSeconds(60)).claim("context", "tenant")
        .claim("tenant_id", tenant.toString()).claim("permissions", List.of("hr:getMyEmployee")).build();
    SecurityContextHolder.getContext().setAuthentication(new TenantJwtAuthenticationConverter().convert(jwt));
    context.run(app -> {
      var builder = app.getBean("serviceRestClientBuilder", RestClient.Builder.class).clone();
      var server = MockRestServiceServer.bindTo(builder).build();
      server.expect(requestTo(PATH + "/me")).andExpect(header("Authorization", "Bearer original-user-jwt"))
          .andRespond(withSuccess("{\"id\":1001,\"status\":\"ACTIVE\"}", MediaType.APPLICATION_JSON));
      server.expect(requestTo(PATH + "/me")).andRespond(withStatus(HttpStatus.NOT_FOUND));
      server.expect(requestTo(PATH + "/me")).andRespond(withException(new SocketTimeoutException("timeout")));
      var adapter = new HrEmployeeAdapter(builder);
      assertThat(adapter.findMe(tenant, sub)).get().extracting(EmployeeQueryPort.Employee::id).isEqualTo(1001L);
      assertThat(adapter.findMe(tenant, sub)).isEmpty();
      assertThatThrownBy(() -> adapter.findMe(tenant, sub)).isInstanceOfSatisfying(ErrorResponseException.class,
          e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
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
      server.expect(requestTo(PATH + "/1")).andRespond(withStatus(HttpStatus.NOT_FOUND));
      for (HttpStatus status : List.of(HttpStatus.NOT_FOUND, HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN,
          HttpStatus.INTERNAL_SERVER_ERROR)) {
        server.expect(requestTo(PATH + "/1")).andRespond(withStatus(status).body("remote body"));
      }
      server.expect(requestTo(PATH + "/1")).andRespond(withException(new SocketTimeoutException("timeout")));
      var adapter = new HrEmployeeAdapter(builder);
      assertThat(adapter.findById(tenant, 1)).isEmpty();
      var assignments = new AssignmentService(adapter, org.mockito.Mockito.mock(AssignmentRepository.class));
      assertThatThrownBy(() -> assignments.detail(tenant, 1)).isInstanceOfSatisfying(ErrorResponseException.class,
          failure -> {
            assertThat(failure.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(failure.getBody().getProperties()).containsEntry("code", "EMPLOYEE_NOT_FOUND");
          });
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
    var filter = new EmployeeQueryPort.Filter(10L, "20", "E100");
    assertThat(local.list(LocalEmployeeAdapter.TEST_TENANT, filter, 1, 1).content())
        .extracting(EmployeeQueryPort.Employee::id).containsExactly(1005L);
    assertThat(local.list(java.util.UUID.randomUUID(), filter, 0, 20).content()).isEmpty();
    assertThat(local.findById(LocalEmployeeAdapter.TEST_TENANT, 1006)).get().satisfies(employee -> {
      assertThat(employee.departmentId()).isNull();
      assertThat(employee.departmentName()).isNull();
      assertThat(employee.positionId()).isNull();
      assertThat(employee.positionName()).isNull();
    });
    assertThat(local.findById(LocalEmployeeAdapter.TEST_TENANT, 9999)).isEmpty();
    assertThat(local.findByIds(LocalEmployeeAdapter.TEST_TENANT, List.of(1006L, 9999L)))
        .extracting(EmployeeQueryPort.Employee::id).containsExactly(1006L);
    assertThatThrownBy(() -> local.findByIds(LocalEmployeeAdapter.TEST_TENANT,
        LongStream.rangeClosed(1, 201).boxed().toList())).isInstanceOfSatisfying(ErrorResponseException.class,
        failure -> assertThat(failure.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    var runner = context.withUserConfiguration(HrEmployeeAdapter.class, LocalEmployeeAdapter.class);
    runner.run(app -> assertThat(app).hasSingleBean(HrEmployeeAdapter.class));
    runner.withPropertyValues("payroll.employee.source=local", "spring.profiles.active=production")
        .run(app -> assertThat(app).doesNotHaveBean(EmployeeQueryPort.class));
    runner.withPropertyValues("payroll.employee.source=local", "spring.profiles.active=local")
        .run(app -> assertThat(app).hasSingleBean(LocalEmployeeAdapter.class));
  }
}

package com.goodlifecoder.groupware.assignment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.goodlifecoder.groupware.employee.EmployeeQueryPort;
import com.goodlifecoder.groupware.employee.LocalEmployeeAdapter;
import com.goodlifecoder.groupware.support.PayrollPostgresTestSupport;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

/** 실제 PostgreSQL과 로컬 직원 어댑터로 JWT 권한·배정 이력·롤백을 HTTP 계약에서 확인한다. */
@ActiveProfiles("local")
@SpringBootTest(properties = {
    "spring.config.location=classpath:/application.yaml", "spring.cloud.config.enabled=false",
    "spring.cloud.bus.enabled=false", "eureka.client.enabled=false",
    "spring.cloud.compatibility-verifier.enabled=false", "payroll.employee.source=local"
})
class AssignmentIntegrationTest {
  private static final PayrollPostgresTestSupport DB = new PayrollPostgresTestSupport("gp38");
  private static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final String PATH = "/payroll/assignments";
  private static final String DETAIL = PATH + "/employees/{id}";
  private static final String READ = "payroll:getAssignments";
  private static final String WRITE = "payroll:saveAssignments";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbc;
  @MockitoSpyBean private LocalEmployeeAdapter employees;
  @MockitoSpyBean private AssignmentRepository repository;
  private MockMvc mvc;
  private long structure;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) throws Exception {
    DB.configure(properties);
  }

  @AfterAll
  static void clean() throws Exception {
    DB.clean();
  }

  @BeforeEach
  void setup() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    for (String table : List.of("payroll_assignment_items", "payroll_assignments",
        "payroll_structure_items", "payroll_structures", "payroll_elements")) {
      jdbc.update("DELETE FROM " + table + " WHERE tenant_id = ?", TENANT);
    }
    structure = structure(TENANT, "MONTHLY");
  }

  @Test
  void combinesHrPageAndAssignmentStatesAndPagesAfterStatusFilter() throws Exception {
    save(1001, form("2026-12-01")).andExpect(status().isOk());
    var assigned = form("2026-12-01");
    assigned.put("insuranceAcquiredDate", "2026-12-01");
    save(1002, assigned).andExpect(status().isOk());
    perform(get(PATH).param("size", "3")).andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(5)).andExpect(jsonPath("$.totalPages").value(2))
        .andExpect(jsonPath("$.content[0].status").value("MISSING_INFO"))
        .andExpect(jsonPath("$.content[1].status").value("ASSIGNED"))
        .andExpect(jsonPath("$.content[2].status").value("UNASSIGNED"))
        .andExpect(jsonPath("$.content[2].assignmentId").isEmpty());
    perform(get(PATH).param("status", "UNASSIGNED").param("size", "1").param("page", "1"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.content[0].employeeId").value(1004));
    perform(get(PATH).param("departmentId", "10").param("employmentType", "20").param("q", "1005"))
        .andExpect(jsonPath("$.content[0].employeeStatus").value("ON_LEAVE"));
    doReturn(new EmployeeQueryPort.Page(List.of(), 0, 200, 2001, 11))
        .when(employees).list(eq(TENANT), any(), eq(0), eq(200));
    problem(perform(get(PATH).param("status", "ASSIGNED")), 400, "TOO_MANY_EMPLOYEES");
    doThrow(new org.springframework.web.client.ResourceAccessException("test timeout"))
        .when(employees).list(eq(TENANT), any(), eq(0), eq(20));
    problem(perform(get(PATH)), 503, "SERVICE_UNAVAILABLE");
  }

  @Test
  void createsHistoryAndUpdatesSameDateWithoutReplacingPersonalItemId() throws Exception {
    long element = element(TENANT, "PERSONAL");
    var original = form("2026-10-01");
    original.put("items", List.of(Map.of("elementId", element, "action", "ADD", "amount", 150000)));
    save(1001, original).andExpect(status().isOk()).andExpect(jsonPath("$.current.version").value(0))
        .andExpect(jsonPath("$.employee.id").value(1001));
    long itemId = personalItemId();
    original.putAll(Map.of("version", 0, "taxFamilyCount", 3, "taxChildCount", 1,
        "insuranceAcquiredDate", "2026-10-01", "baseAmount", 3500000));
    save(1001, original).andExpect(status().isOk()).andExpect(jsonPath("$.history").isEmpty())
        .andExpect(jsonPath("$.current.version").value(1));
    assertThat(personalItemId()).isEqualTo(itemId);
    original.put("version", 1);
    original.put("pension", false);
    save(1001, original).andExpect(status().isOk()).andExpect(jsonPath("$.history").isEmpty())
        .andExpect(jsonPath("$.current.version").value(2));
    original.putAll(Map.of("version", 2, "startDate", "2026-12-01", "baseAmount", 4000000));
    save(1001, original).andExpect(status().isOk())
        .andExpect(jsonPath("$.history[0].endDate").value("2026-11-30"))
        .andExpect(jsonPath("$.current.version").value(3))
        .andExpect(jsonPath("$.current.items[0].amount").value(150000));
    problem(save(1001, original), 409, "VERSION_CONFLICT");
    original.putAll(Map.of("version", 3, "startDate", "2026-09-01"));
    problem(save(1001, original), 400, "START_DATE_BEFORE_CURRENT");
  }

  @Test
  void validatesRequiredItemsModesAndPersonalRulesBeforeChangingTheCurrentRow() throws Exception {
    long required = element(TENANT, "BASE_PAY");
    long voluntary = element(TENANT, "MEAL");
    jdbc.update("""
        INSERT INTO payroll_structure_items(tenant_id, structure_id, element_id, required_yn)
        VALUES (?, ?, ?, 'Y'), (?, ?, ?, 'N')
        """, TENANT, structure, required, TENANT, structure, voluntary);
    var form = form("2026-11-01");
    form.put("items", List.of(Map.of("elementId", voluntary, "action", "EXCLUDE")));
    save(1001, form).andExpect(status().isOk()).andExpect(jsonPath("$.current.items[0].amount").isEmpty());
    invalid(save(1001, form), "version", "REQUIRED");
    form.put("version", 0);
    form.remove("items");
    invalid(save(1001, form), "items", "REQUIRED");
    form.put("items", null);
    invalid(save(1001, form), "items", "REQUIRED");
    form.put("items", List.of(Map.of("elementId", required, "action", "EXCLUDE")));
    problem(save(1001, form), 400, "REQUIRED_ELEMENT_EXCLUDED");
    form.put("items", List.of(Map.of("elementId", voluntary, "action", "ADD", "amount", 5)));
    invalid(save(1001, form), "items[0].elementId", "INVALID_VALUE");
    form.put("items", List.of());
    form.put("inputMode", "ANNUAL");
    invalid(save(1001, form), "inputMode", "INPUT_MODE_MISMATCH");
    perform(get(DETAIL, 1001)).andExpect(jsonPath("$.current.version").value(0))
        .andExpect(jsonPath("$.current.items[0].elementId").value(voluntary));
  }

  @Test
  void statusFilterReadsPastTheFirstHrPage() throws Exception {
    var firstPage = employees.list(TENANT, new EmployeeQueryPort.Filter(10L, null, null), 0, 3);
    var secondPage = employees.list(TENANT, new EmployeeQueryPort.Filter(20L, null, null), 0, 2);
    doReturn(new EmployeeQueryPort.Page(firstPage.content(), 0, 200, 205, 2))
        .when(employees).list(eq(TENANT), any(), eq(0), eq(200));
    doReturn(new EmployeeQueryPort.Page(secondPage.content(), 1, 200, 205, 2))
        .when(employees).list(eq(TENANT), any(), eq(1), eq(200));
    perform(get(PATH).param("status", "UNASSIGNED").param("page", "3").param("size", "1"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(5))
        .andExpect(jsonPath("$.content[0].employeeId").value(1003));
  }

  @Test
  void keepsExistingDisabledStructureAndItemsButRejectsNewConnections() throws Exception {
    long element = element(TENANT, "PERSONAL");
    var form = form("2026-12-01");
    form.put("items", List.of(Map.of("elementId", element, "action", "ADD", "amount", 1000)));
    save(1001, form).andExpect(status().isOk());
    jdbc.update("UPDATE payroll_elements SET use_yn = 'N' WHERE tenant_id = ? AND id = ?", TENANT, element);
    invalid(save(1002, form), "items[0].elementId", "ELEMENT_NOT_USABLE");
    jdbc.update("UPDATE payroll_structures SET use_yn = 'N' WHERE tenant_id = ? AND id = ?", TENANT, structure);
    invalid(save(1002, form), "structureId", "STRUCTURE_NOT_USABLE");
    form.put("version", 0);
    save(1001, form).andExpect(status().isOk()).andExpect(jsonPath("$.current.items[0].elementId").value(element));
  }

  @Test
  void hidesForeignEmployeesAssignmentsStructuresAndElements() throws Exception {
    UUID other = UUID.randomUUID();
    long foreign = structure(other, "MONTHLY");
    long foreignElement = element(other, "PRIVATE");
    jdbc.update("""
        INSERT INTO payroll_assignments(tenant_id, employee_id, structure_id, input_mode, base_amount, start_date)
        VALUES (?, 1001, ?, 'MONTHLY', 700, DATE '2026-01-01')
        """, other, foreign);
    perform(get(PATH)).andExpect(jsonPath("$.content[0].status").value("UNASSIGNED"));
    problem(mvc.perform(get(DETAIL, 1001).header("Authorization", token(other, "tenant", READ))), 404,
        "EMPLOYEE_NOT_FOUND");
    problem(mvc.perform(body(put(DETAIL, 1001), form("2026-12-01"))
        .header("Authorization", token(other, "tenant", WRITE))), 404, "EMPLOYEE_NOT_FOUND");
    var form = form("2026-12-01");
    form.put("structureId", foreign);
    invalid(save(1001, form), "structureId", "STRUCTURE_NOT_USABLE");
    form.put("structureId", structure);
    form.put("items", List.of(Map.of("elementId", foreignElement, "action", "ADD", "amount", 1)));
    invalid(save(1001, form), "items[0].elementId", "ELEMENT_NOT_USABLE");
  }

  @Test
  void enforcesPermissionsAndTenantContext() throws Exception {
    problem(mvc.perform(get(PATH)), 401, "AUTHENTICATION_REQUIRED");
    for (String scope : List.of("account", "platform")) {
      problem(mvc.perform(get(PATH).header("Authorization", token(null, scope, READ, WRITE))), 403, "ACCESS_DENIED");
    }
    problem(mvc.perform(body(put(DETAIL, 1001), form("2026-12-01"))
        .header("Authorization", token(TENANT, "tenant", READ))), 403, "ACCESS_DENIED");
    String sql = new ClassPathResource("db/roles-payroll-service.sql").getContentAsString(StandardCharsets.UTF_8);
    var rolePermissions = java.util.regex.Pattern.compile("ARRAY\\[([^]]+)\\]").matcher(sql);
    for (int role = 0; role < 2; role++) {
      assertThat(rolePermissions.find()).isTrue();
      String[] permissions = rolePermissions.group(1).replace("'", "").split(",");
      String token = token(TENANT, "tenant", permissions);
      mvc.perform(get(PATH).header("Authorization", token)).andExpect(status().isOk());
      mvc.perform(body(post(PATH + "/bulk"), bulk(List.of(1001), "2026-12-01"))
          .header("Authorization", token)).andExpect(status().isOk());
    }
  }

  @Test
  void excludesResignedEmployeesFromDefaultListButAllowsDetailAndAssignment() throws Exception {
    perform(get(PATH)).andExpect(jsonPath("$.content[*].employeeId",
        org.hamcrest.Matchers.not(hasItem(1006))));
    perform(get(DETAIL, 1006)).andExpect(status().isOk())
        .andExpect(jsonPath("$.employee.status").value("RESIGNED"))
        .andExpect(jsonPath("$.employee.departmentId").isEmpty());
    save(1006, form("2026-12-01")).andExpect(status().isOk());
    perform(body(post(PATH + "/bulk"), bulk(List.of(1006), "2027-01-01")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.assigned").value(1));
  }

  @Test
  void bulkDeduplicatesCarriesTaxAndInsuranceAndRollsBackOnFailure() throws Exception {
    var existing = form("2026-12-01");
    existing.putAll(Map.of("taxFamilyCount", 3, "taxChildCount", 1, "withholdingRate", 80, "health", false,
        "insuranceAcquiredDate", "2026-10-01", "items",
        List.of(Map.of("elementId", element(TENANT, "ADDON"), "action", "ADD", "amount", 1000))));
    save(1002, existing).andExpect(status().isOk());
    problem(perform(body(post(PATH + "/bulk"), bulk(List.of(1001, 9999), "2026-12-01"))),
        404, "EMPLOYEE_NOT_FOUND").andExpect(jsonPath("$.employeeIds[0]").value(9999));
    problem(perform(body(post(PATH + "/bulk"), bulk(List.of(1002, 1001), "2026-11-01"))),
        400, "START_DATE_BEFORE_CURRENT").andExpect(jsonPath("$.employeeId").value(1002));
    perform(get(DETAIL, 1001)).andExpect(jsonPath("$.current").isEmpty());
    perform(body(post(PATH + "/bulk"), bulk(List.of(1002, 1001, 1002), "2027-01-01")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.assigned").value(2));
    perform(get(DETAIL, 1001)).andExpect(jsonPath("$.current.taxFamilyCount").value(1))
        .andExpect(jsonPath("$.current.withholdingRate").value(100)).andExpect(jsonPath("$.current.pension").value(true));
    perform(get(DETAIL, 1002)).andExpect(jsonPath("$.current.taxFamilyCount").value(3))
        .andExpect(jsonPath("$.current.withholdingRate").value(80)).andExpect(jsonPath("$.current.health").value(false))
        .andExpect(jsonPath("$.current.insuranceAcquiredDate").value("2026-10-01"))
        .andExpect(jsonPath("$.current.items").isEmpty());
  }

  @Test
  void concurrentFirstAssignmentConflictsAndStructureCountsTheWinner() throws Exception {
    var barrier = new CyclicBarrier(2);
    // 두 트랜잭션 모두 현재 배정이 없음을 확인한 뒤 INSERT하도록 맞춘다.
    doAnswer(call -> {
      var row = call.callRealMethod();
      if (row == null) barrier.await(10, TimeUnit.SECONDS);
      return row;
    }).when(repository).lockCurrent(TENANT, 1001);
    try (var pool = Executors.newFixedThreadPool(2)) {
      Callable<ResultActions> task = () -> save(1001, form("2026-12-01"));
      var results = pool.invokeAll(List.of(task, task));
      var first = results.get(0).get();
      var second = results.get(1).get();
      int status1 = first.andReturn().getResponse().getStatus();
      int status2 = second.andReturn().getResponse().getStatus();
      assertThat(List.of(status1, status2)).containsExactlyInAnyOrder(200, 409);
      problem(status1 == 409 ? first : second, 409, "VERSION_CONFLICT");
    }
    String approver = token(TENANT, "tenant", "payroll:getStructures", "payroll:saveStructures");
    mvc.perform(get("/payroll/structures").header("Authorization", approver))
        .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].headcount").value(1));
    problem(mvc.perform(delete("/payroll/structures/{id}", structure).param("version", "0")
        .header("Authorization", approver)), 409, "STRUCTURE_IN_USE");
  }

  private Map<String, Object> form(String date) {
    return new LinkedHashMap<>(Map.of("structureId", structure, "inputMode", "MONTHLY", "baseAmount", 3000000,
        "startDate", date, "taxFamilyCount", 1, "taxChildCount", 0, "withholdingRate", 100, "items", List.of()));
  }

  private Map<String, Object> bulk(List<Integer> ids, String date) {
    return Map.of("employeeIds", ids, "structureId", structure, "inputMode", "MONTHLY",
        "baseAmount", 3000000, "startDate", date);
  }

  private ResultActions save(long id, Object payload) throws Exception {
    return perform(body(put(DETAIL, id), payload));
  }

  private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(request.header("Authorization", token(TENANT, "tenant", READ, WRITE)));
  }

  private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Object payload) {
    return request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(payload));
  }

  private String token(UUID tenant, String scope, String... permissions) throws Exception {
    return DB.token(tenant, scope, permissions);
  }

  private ResultActions problem(ResultActions result, int statusCode, String code) throws Exception {
    return result.andExpect(status().is(statusCode)).andExpect(jsonPath("$.code").value(code));
  }

  private void invalid(ResultActions result, String field, String code) throws Exception {
    problem(result, 400, "VALIDATION_FAILED")
        .andExpect(jsonPath("$.errors[?(@.field == '%s')].code", field).value(hasItem(code)));
  }

  private long structure(UUID tenant, String payType) {
    return jdbc.queryForObject("""
        INSERT INTO payroll_structures(tenant_id, name, pay_type, pay_day_rule)
        VALUES (?, 'General', ?, 'THIS_MONTH_25') RETURNING id
        """, Long.class, tenant, payType);
  }

  private long element(UUID tenant, String code) {
    return jdbc.queryForObject("""
        INSERT INTO payroll_elements(tenant_id, code, name, kind, category, calc_type)
        VALUES (?, ?, ?, 'PAYMENT', 'FIXED', 'FIXED') RETURNING id
        """, Long.class, tenant, code, code);
  }

  private long personalItemId() {
    return jdbc.queryForObject("SELECT id FROM payroll_assignment_items WHERE tenant_id = ?", Long.class, TENANT);
  }
}

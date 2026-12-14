package com.goodlifecoder.groupware.payslip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItems;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.goodlifecoder.groupware.employee.LocalEmployeeAdapter;
import com.goodlifecoder.groupware.support.PayrollPostgresTestSupport;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 실제 PostgreSQL 스키마와 서명한 JWT로 발급·공개·본인 열람 및 SENT 회귀를 확인한다. */
@ActiveProfiles("local")
@SpringBootTest(properties = {
    "spring.config.location=classpath:/application.yaml", "spring.cloud.config.enabled=false",
    "spring.cloud.bus.enabled=false", "eureka.client.enabled=false",
    "spring.cloud.compatibility-verifier.enabled=false", "payroll.employee.source=local"
})
class PayslipIntegrationTest {
  private static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final String SUBJECT = "33333333-3333-3333-3333-333333333333";
  private static final String ADMIN = "/payroll/payslips";
  private static final String MINE = "/payroll/my-payslips";
  private static final String[] RIGHTS = {"payroll:issuePayslips", "payroll:getPayslips", "payroll:sendPayslips",
      "payroll:getRuns", "payroll:editRun", "payroll:confirmRun"};
  private static final PayrollPostgresTestSupport DB = new PayrollPostgresTestSupport("gp34");
  private static final JsonMapper JSON = JsonMapper.builder().build();
  @Autowired WebApplicationContext context;
  @Autowired JdbcTemplate jdbc;
  @MockitoSpyBean LocalEmployeeAdapter employees;
  private MockMvc mvc;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws Exception { DB.configure(registry, "03-seed.sql"); }

  @AfterAll static void clean() throws Exception { DB.clean(); }

  @BeforeEach
  void setup() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    for (String table : List.of("payroll_payslip_deliveries", "payroll_payslips", "payroll_run_line_items",
        "payroll_run_step_logs", "payroll_run_lines", "payroll_runs", "payroll_structures")) {
      jdbc.update("DELETE FROM " + table + " WHERE tenant_id = ?", TENANT);
    }
  }

  @Test
  void issuesIncludedLinesOnceAndFreezesAllSnapshotValues() throws Exception {
    long run = run(TENANT, "2026-12", "REVIEW");
    long mine = line(TENANT, run, 1001, true, "김하늘");
    line(TENANT, run, 1002, true, "이바다");
    line(TENANT, run, 1003, false, "-");
    code(issue(run), 409, "RUN_NOT_CONFIRMED");
    jdbc.update("UPDATE payroll_runs SET status = 'CONFIRMED' WHERE tenant_id = ? AND id = ?", TENANT, run);
    issue(run).andExpect(status().isOk()).andExpect(jsonPath("$.issued").value(2))
        .andExpect(jsonPath("$.skipped").value(0));
    issue(run).andExpect(jsonPath("$.issued").value(0)).andExpect(jsonPath("$.skipped").value(2));

    long first = slip(TENANT, run, 1001);
    long second = slip(TENANT, run, 1002);
    admin(get(ADMIN + "/{id}", first)).andExpect(jsonPath("$.slipNo").value("2026-12-R-000001"))
        .andExpect(jsonPath("$.payDate").value("2026-12-25"))
        .andExpect(jsonPath("$.periodFrom").value("2026-12-01")).andExpect(jsonPath("$.periodTo").value("2026-12-31"))
        .andExpect(jsonPath("$.employee.positionName").value("팀원"))
        .andExpect(jsonPath("$.attendance.overtimeHours").value(10))
        .andExpect(jsonPath("$.payments[0].name").value("연장근로수당"))
        .andExpect(jsonPath("$.payments[0].amount").value(200000))
        .andExpect(jsonPath("$.payments[1].amount").value(3000000))
        .andExpect(jsonPath("$.deductions[0].amount").value(150000))
        .andExpect(jsonPath("$.totalPayment").value(3200000))
        .andExpect(jsonPath("$.totalDeduction").value(150000)).andExpect(jsonPath("$.netPay").value(3050000))
        .andExpect(jsonPath("$.calcMethods[0].formula").value("통상시급 × 1.5 × 10h"))
        .andExpect(jsonPath("$.calcMethods[1].formula").value("기준소득월액 × 요율"))
        .andExpect(jsonPath("$.footer").value("문의 인사팀")).andExpect(jsonPath("$.companyName").isEmpty());
    admin(get(ADMIN + "/{id}", second)).andExpect(jsonPath("$.slipNo").value("2026-12-R-000002"));
    assertThat(jdbc.queryForObject("SELECT pdf_key FROM payroll_payslips WHERE tenant_id = ? AND id = ?",
        String.class, TENANT, first)).isNull();

    // 발급 후 원본 이름·금액을 DB에서 강제로 바꿔도 화면 본문과 그리드가 발급 JSON을 사용한다.
    jdbc.update("UPDATE payroll_run_lines SET employee_name = '바뀐 이름', total_net = 999 WHERE tenant_id = ? AND id = ?",
        TENANT, mine);
    admin(get(ADMIN).param("payMonth", "2026-12").param("departmentId", "10").param("runType", "REGULAR")
        .param("status", "NOT_SENT").param("q", "김하")).andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].employeeName").value("김하늘"))
        .andExpect(jsonPath("$.content[0].departmentName").value("개발팀"))
        .andExpect(jsonPath("$.content[0].totalNet").value(3050000));
    admin(get(ADMIN + "/{id}", first)).andExpect(jsonPath("$.employee.name").value("김하늘"))
        .andExpect(jsonPath("$.readAt").isEmpty());
  }

  @Test
  void rollsBackEntireIssueIfAnyIncludedLineLacksRequiredDetails() throws Exception {
    long run = run(TENANT, "2026-12", "CONFIRMED");
    line(TENANT, run, 1001, true, "김하늘");
    long missing = line(TENANT, run, 1002, true, "(정보 없음)");
    long noPayments = line(TENANT, run, 1003, true, "박나무");
    jdbc.update("""
        UPDATE payroll_run_line_items SET calc_detail = null WHERE tenant_id = ? AND line_id = ? AND element_id = ?
        """, TENANT, missing, element(TENANT, "OVERTIME"));
    jdbc.update("DELETE FROM payroll_run_line_items WHERE tenant_id = ? AND line_id = ? AND kind = 'PAYMENT'",
        TENANT, noPayments);
    code(issue(run), 400, "PAYSLIP_REQUIRED_FIELD_MISSING")
        .andExpect(jsonPath("$.lineIds.length()").value(2))
        .andExpect(jsonPath("$.lineIds[0]").value(missing))
        .andExpect(jsonPath("$.lineIds[1]").value(noPayments))
        .andExpect(jsonPath("$.fields", hasItems("employeeName", "calcDetail", "payments")));
    admin(get(ADMIN)).andExpect(jsonPath("$.totalElements").value(0));
  }

  @Test
  void publishesOnlyChosenSlipsAndRecordsAttemptsAndFirstRead() throws Exception {
    long run = run(TENANT, "2026-12", "CONFIRMED");
    line(TENANT, run, 1001, true, "김하늘");
    line(TENANT, run, 1002, true, "이바다");
    issue(run).andExpect(status().isOk());
    long mine = slip(TENANT, run, 1001);
    long other = slip(TENANT, run, 1002);
    my(get(MINE)).andExpect(jsonPath("$.content").isEmpty());
    code(my(get(MINE + "/{id}", mine)), 404, "RESOURCE_NOT_FOUND");
    code(send(List.of(mine), List.of("APP", "EMAIL")), 400, "VALIDATION_FAILED")
        .andExpect(jsonPath("$.errors[0].field").value("channels"))
        .andExpect(jsonPath("$.errors[0].code").value("NOT_SUPPORTED"));
    code(send(List.of(mine, Long.MAX_VALUE), List.of("APP")), 404, "RESOURCE_NOT_FOUND")
        .andExpect(jsonPath("$.payslipIds[0]").value(Long.MAX_VALUE));
    admin(get(ADMIN + "/{id}", mine)).andExpect(jsonPath("$.status").value("NOT_SENT"))
        .andExpect(jsonPath("$.deliveries").isEmpty());

    send(List.of(mine, mine), List.of("APP")).andExpect(status().isOk())
        .andExpect(jsonPath("$.sent").value(1)).andExpect(jsonPath("$.failed").value(0));
    admin(get(ADMIN + "/{id}", mine)).andExpect(jsonPath("$.status").value("SENT"))
        .andExpect(jsonPath("$.readAt").isEmpty()).andExpect(jsonPath("$.deliveries[0].channel").value("APP"));
    assertThat(readAt(mine)).isNull();
    my(get(MINE).param("year", "2026").param("employeeId", "1002"))
        .andExpect(jsonPath("$.content.length()").value(1)).andExpect(jsonPath("$.content[0].isNew").value(true));
    my(get(MINE).param("year", "2025")).andExpect(jsonPath("$.content").isEmpty());
    my(get(MINE + "/{id}", mine)).andExpect(status().isOk()).andExpect(jsonPath("$.employee.name").value("김하늘"));
    OffsetDateTime read = readAt(mine);
    assertThat(read).isNotNull();
    my(get(MINE + "/{id}", mine)).andExpect(status().isOk());
    send(List.of(mine), List.of("APP")).andExpect(status().isOk());
    assertThat(readAt(mine)).isEqualTo(read);
    admin(get(ADMIN + "/{id}", mine)).andExpect(jsonPath("$.status").value("READ"))
        .andExpect(jsonPath("$.deliveries[1].attemptNo").value(2));
    my(get(MINE)).andExpect(jsonPath("$.content[0].isNew").value(false));
    assertThat(jdbc.queryForObject("""
        SELECT sent_by FROM payroll_payslip_deliveries WHERE tenant_id = ? AND payslip_id = ? AND attempt_no = 2
        """, UUID.class, TENANT, mine)).isEqualTo(UUID.fromString(SUBJECT));

    admin(get("/payroll/runs/{id}", run)).andExpect(jsonPath("$.status").value("CONFIRMED"));
    send(List.of(other), List.of("APP")).andExpect(status().isOk());
    code(my(get(MINE + "/{id}", other)), 404, "RESOURCE_NOT_FOUND");
    admin(get("/payroll/runs/{id}", run)).andExpect(jsonPath("$.version").value(1))
        .andExpect(jsonPath("$.status").value("SENT"));
    issue(run).andExpect(jsonPath("$.skipped").value(2));
  }

  @Test
  void sentRunRemainsVisibleAndRejectsPayrollMutations() throws Exception {
    long run = run(TENANT, "2026-12", "CONFIRMED");
    line(TENANT, run, 1001, true, "김하늘");
    issue(run).andExpect(status().isOk());
    send(List.of(slip(TENANT, run, 1001)), List.of("APP")).andExpect(status().isOk());

    admin(get("/payroll/runs/{id}", run)).andExpect(jsonPath("$.status").value("SENT"))
        .andExpect(jsonPath("$.version").value(1));
    admin(get("/payroll/runs").param("status", "SENT")).andExpect(jsonPath("$.content[0].status").value("SENT"));
    for (String suffix : List.of("calculate", "targets/reload", "lines/batch", "confirm", "steps/ATTENDANCE/unlock")) {
      code(admin(post("/payroll/runs/" + run + "/" + suffix).contentType("application/json").content("{\"version\":1}")),
          409, "RUN_ALREADY_CONFIRMED");
    }
  }

  @Test
  void blocksCrossTenantTargetsAndSeparatesMemberAndPublisherPermissions() throws Exception {
    UUID foreign = UUID.randomUUID();
    long foreignRun = run(foreign, "2026-12", "CONFIRMED");
    line(foreign, foreignRun, 1001, true, "다른 회사");
    code(issue(foreignRun), 404, "RESOURCE_NOT_FOUND");
    mvc.perform(post("/payroll/runs/{id}/payslips", foreignRun).header("Authorization",
        token(foreign, SUBJECT, RIGHTS))).andExpect(status().isOk());
    long foreignSlip = slip(foreign, foreignRun, 1001);
    code(admin(get(ADMIN + "/{id}", foreignSlip)), 404, "RESOURCE_NOT_FOUND");
    code(send(List.of(foreignSlip), List.of("APP")), 404, "RESOURCE_NOT_FOUND");
    code(my(get(MINE + "/{id}", foreignSlip)), 404, "RESOURCE_NOT_FOUND");
    code(my(get(ADMIN)), 403, "ACCESS_DENIED");
    code(my(post("/payroll/runs/{id}/payslips", foreignRun)), 403, "ACCESS_DENIED");
    code(mvc.perform(post(ADMIN + "/send").contentType("application/json")
        .content("{\"payslipIds\":[1],\"channels\":[\"APP\"]}")
        .header("Authorization", token(TENANT, SUBJECT, "payroll:getPayslips"))), 403, "ACCESS_DENIED");
    code(mvc.perform(get(MINE).header("Authorization",
        token(TENANT, UUID.randomUUID().toString(), "payroll:getMyPayslips"))), 404, "MY_EMPLOYEE_NOT_LINKED");
    doThrow(new ErrorResponseException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
        serviceUnavailable(), null)).when(employees).findMe(eq(TENANT), eq(SUBJECT));
    code(my(get(MINE)), 503, "SERVICE_UNAVAILABLE");
  }

  @Test
  void concurrentIssueAndSendSerializeNumbersAndDeliveryAttempts() throws Exception {
    long run = run(TENANT, "2026-12", "CONFIRMED");
    line(TENANT, run, 1001, true, "김하늘");
    try (var pool = Executors.newFixedThreadPool(2)) {
      Callable<Integer> issue = () -> json(issue(run).andExpect(status().isOk())).path("issued").asInt();
      var results = pool.invokeAll(List.of(issue, issue));
      assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(0, 1);
      long slip = slip(TENANT, run, 1001);
      Callable<Void> send = () -> {
        send(List.of(slip), List.of("APP")).andExpect(status().isOk());
        return null;
      };
      for (var result : pool.invokeAll(List.of(send, send))) result.get();
      admin(get(ADMIN + "/{id}", slip)).andExpect(jsonPath("$.deliveries.length()").value(2))
          .andExpect(jsonPath("$.deliveries[0].attemptNo").value(1))
          .andExpect(jsonPath("$.deliveries[1].attemptNo").value(2));
      admin(get("/payroll/runs/{id}", run)).andExpect(jsonPath("$.version").value(1));
    }
  }

  private org.springframework.http.ProblemDetail serviceUnavailable() {
    var body = org.springframework.http.ProblemDetail.forStatus(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
    body.setProperty("code", "SERVICE_UNAVAILABLE");
    return body;
  }

  private long run(UUID tenant, String month, String status) {
    long structure = jdbc.queryForObject("""
        INSERT INTO payroll_structures(tenant_id, name, pay_type, pay_day_rule, payslip_footer)
        VALUES (?, ?, 'MONTHLY', 'THIS_MONTH_25', '문의 인사팀') RETURNING id
        """, Long.class, tenant, month);
    return jdbc.queryForObject("""
        INSERT INTO payroll_runs(tenant_id, name, pay_month, pay_date, period_from, period_to, status, structure_id)
        VALUES (?, '정기', ?, DATE '2026-12-25', DATE '2026-12-01', DATE '2026-12-31', ?, ?) RETURNING id
        """, Long.class, tenant, month, status, structure);
  }

  private long line(UUID tenant, long run, long employee, boolean included, String name) {
    long line = jdbc.queryForObject("""
        INSERT INTO payroll_run_lines(tenant_id, run_id, employee_id, emp_no, employee_name, included_yn,
          department_id, department_name, position_name, work_days, work_hours, overtime_hours,
          total_payment, total_deduction, total_net)
        VALUES (?, ?, ?, ?, ?, ?, 10, '개발팀', '팀원', 20, 160, 10, 3200000, 150000, 3050000) RETURNING id
        """, Long.class, tenant, run, employee, "E" + employee, name, included ? "Y" : "N");
    if (included) {
      item(tenant, line, "BASE_PAY", "기본급", "PAYMENT", 3000000, null, 2);
      item(tenant, line, "OVERTIME", "연장근로수당", "PAYMENT", 200000, "통상시급 × 1.5 × 10h", 1);
      item(tenant, line, "NATIONAL_PENSION", "국민연금", "DEDUCTION", 150000, null, 3);
    }
    return line;
  }

  private long element(UUID tenant, String code) {
    if (!TENANT.equals(tenant)) {
      jdbc.update("""
          INSERT INTO payroll_elements(tenant_id, code, name, kind, category, taxable_yn, calc_type, formula_text)
          SELECT ?, code, name, kind, category, taxable_yn, calc_type, formula_text FROM payroll_elements
          WHERE tenant_id = ? AND code = ? ON CONFLICT (tenant_id, code) DO NOTHING
          """, tenant, TENANT, code);
    }
    return jdbc.queryForObject("SELECT id FROM payroll_elements WHERE tenant_id = ? AND code = ?", Long.class, tenant, code);
  }

  private void item(UUID tenant, long line, String code, String name, String kind, long amount, String detail, int order) {
    jdbc.update("""
        INSERT INTO payroll_run_line_items(tenant_id, line_id, element_id, element_name, kind, taxable_yn,
          calculated_amount, amount, calc_detail, sort_order)
        VALUES (?, ?, ?, ?, ?, 'Y', ?, ?, ?, ?)
        """, tenant, line, element(tenant, code), name, kind, amount - 1, amount, detail, order);
  }

  private long slip(UUID tenant, long run, long employee) {
    return jdbc.queryForObject("""
        SELECT id FROM payroll_payslips WHERE tenant_id = ? AND run_id = ? AND employee_id = ?
        """, Long.class, tenant, run, employee);
  }

  private OffsetDateTime readAt(long slip) {
    return jdbc.queryForObject("SELECT read_at FROM payroll_payslips WHERE tenant_id = ? AND id = ?",
        (rs, i) -> rs.getObject(1, OffsetDateTime.class), TENANT, slip);
  }

  private ResultActions issue(long run) throws Exception { return admin(post("/payroll/runs/{id}/payslips", run)); }
  private ResultActions send(List<Long> ids, List<String> channels) throws Exception {
    return admin(post(ADMIN + "/send").contentType("application/json")
        .content(JSON.writeValueAsBytes(Map.of("payslipIds", ids, "channels", channels))));
  }
  private ResultActions admin(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
    return mvc.perform(request.header("Authorization", token(TENANT, SUBJECT, RIGHTS)));
  }
  private ResultActions my(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
    return mvc.perform(request.header("Authorization", token(TENANT, SUBJECT, "payroll:getMyPayslips")));
  }
  private String token(UUID tenant, String actor, String... rights) throws Exception {
    return DB.tokenFor(tenant, "tenant", actor, rights);
  }
  private ResultActions code(ResultActions result, int status, String code) throws Exception {
    return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
  }
  private JsonNode json(ResultActions result) throws Exception {
    return JSON.readTree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
  }
}

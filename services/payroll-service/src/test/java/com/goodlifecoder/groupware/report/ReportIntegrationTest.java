
package com.goodlifecoder.groupware.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.goodlifecoder.groupware.employee.EmployeeQueryPort;
import com.goodlifecoder.groupware.employee.LocalEmployeeAdapter;
import com.goodlifecoder.groupware.security.TenantContext;
import com.goodlifecoder.groupware.support.PayrollPostgresTestSupport;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.context.WebApplicationContext;

/** 실제 운영 스키마에서 확정 조건, 집계, 토큰 회사와 엑셀 감사 이력을 확인한다. */
@ActiveProfiles("local")
@SpringBootTest(properties = {
    "spring.config.location=classpath:/application.yaml", "spring.cloud.config.enabled=false",
    "spring.cloud.bus.enabled=false", "eureka.client.enabled=false",
    "spring.cloud.compatibility-verifier.enabled=false", "payroll.employee.source=local"
})
@Import(ReportIntegrationTest.SmallLedger.class)
class ReportIntegrationTest {
  private static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID FOREIGN = UUID.fromString("22222222-2222-2222-2222-222222222222");
  private static final UUID ACTOR = UUID.fromString("33333333-3333-3333-3333-333333333333");
  private static final String REPORTS = "/payroll/reports";
  private static final String READ = "payroll:getReports";
  private static final String EXPORT = "payroll:exportReports";
  private static final String DASHBOARD = "payroll:getDashboard";
  private static final PayrollPostgresTestSupport DB = new PayrollPostgresTestSupport("gp42");

  @Autowired WebApplicationContext context;
  @Autowired JdbcTemplate jdbc;
  @MockitoSpyBean ReportRepository repository;
  @MockitoSpyBean LocalEmployeeAdapter hr;
  private MockMvc mvc;
  private long regular;
  private long extra;
  private long pending;
  private long first;
  private long second;
  private long extraLine;

  @TestConfiguration
  static class SmallLedger {
    @Bean
    @Primary
    ReportService smallLedgerService(ReportRepository repository, ConfirmedPayroll confirmed) {
      return new ReportService(repository, confirmed, 5);
    }
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws Exception {
    DB.configure(registry, "03-seed.sql");
  }

  @AfterAll
  static void clean() throws Exception {
    DB.clean();
  }

  @BeforeEach
  void setup() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    for (String table : List.of("payroll_export_logs", "payroll_payslips", "payroll_run_line_items",
        "payroll_run_lines", "payroll_runs", "payroll_assignments", "payroll_structures")) {
      jdbc.update("DELETE FROM " + table + " WHERE tenant_id IN (?, ?)", TENANT, FOREIGN);
    }

    long lastYear = run(TENANT, "2025-12", "REGULAR", "CONFIRMED", "전년도");
    long pastLine = line(TENANT, lastYear, 1001, "E1001", "옛 이름", 10L, "개발팀", true, 1200, 200);
    item(pastLine, "BASE_PAY", "전년도 기본급", "PAYMENT", 1, 1200, 1200);
    long november = run(TENANT, "2026-11", "REGULAR", "SENT", "11월 정기");
    long previous = line(TENANT, november, 1001, "E1001", "옛 이름", 10L, "옛 부서", true, 6400, 0);
    item(previous, "BASE_PAY", "옛 기본급", "PAYMENT", 1, 6400, 6400);
    long left = line(TENANT, november, 1003, "E1003", "박나무", 20L, "운영팀", true, 600, 100);
    item(left, "MEAL", "식대", "PAYMENT", 5, 600, 600);

    regular = run(TENANT, "2026-12", "REGULAR", "CONFIRMED", "=12월 정기");
    first = line(TENANT, regular, 1001, "+E1001", "@김하늘", 10L, "개발팀", true, 6408, 200);
    item(first, "BASE_PAY", "-새 기본급", "PAYMENT", 1, 6408, 5000);
    item(first, "NATIONAL_PENSION", "국민연금", "DEDUCTION", 0, 200, 200);
    second = line(TENANT, regular, 1002, "E1002", "이바다", 20L, "운영팀", true, 1001, 1);
    line(TENANT, regular, 1004, "E1004", "최봄", null, null, true, 10, 0);
    long excluded = line(TENANT, regular, 9999, "E9999", "제외", 10L, "개발팀", false, 900000, 0);
    item(excluded, "MEAL", "제외된 항목", "PAYMENT", 0, 900000, 900000);

    extra = run(TENANT, "2026-12", "EXTRA", "CONFIRMED", "12월 추가");
    extraLine = line(TENANT, extra, 1001, "+E1001", "@김하늘", 10L, "개발팀", true, 1001, 0);
    item(extraLine, "OVERTIME", "연장 지급", "PAYMENT", 2, 1001, 1001);

    pending = run(TENANT, "2027-01", "REGULAR", "REVIEW", "1월 검토");
    line(TENANT, pending, 1001, "E1001", "검토 중", 10L, "개발팀", true, 999999, 0);
    line(TENANT, pending, 1002, "E1002", "제외", 20L, "운영팀", false, 999999, 0);
    long foreign = run(FOREIGN, "2026-12", "REGULAR", "SENT", "다른 회사");
    line(FOREIGN, foreign, 1001, "E1001", "다른 회사", 10L, "개발팀", true, 888888, 0);
  }

  @Test
  void ledgerUsesOnlyConfirmedIncludedLinesAndLatestSnapshotsWithFinalAmounts() throws Exception {
    long basic = element("BASE_PAY");
    call(ledger("2026-12", "2027-01"), READ).andExpect(status().isOk())
        .andExpect(jsonPath("$.rows.length()").value(4))
        .andExpect(jsonPath("$.rows[0].employeeName").value("@김하늘"))
        .andExpect(jsonPath("$.rows[0].runId").value(regular))
        .andExpect(jsonPath("$.rows[0].amounts['" + basic + "']").value(6408))
        .andExpect(jsonPath("$.rows[3].runType").value("EXTRA"))
        .andExpect(jsonPath("$.elements[0].name").value("-새 기본급"))
        .andExpect(jsonPath("$.elements[1].name").value("연장 지급"))
        .andExpect(jsonPath("$.elements[2].kind").value("DEDUCTION"))
        .andExpect(jsonPath("$.departmentSubtotals[0].departmentName").value("개발팀"))
        .andExpect(jsonPath("$.departmentSubtotals[0].headcount").value(2))
        .andExpect(jsonPath("$.departmentSubtotals[0].totalPayment").value(7409))
        .andExpect(jsonPath("$.departmentSubtotals[2].departmentName").value("(부서 없음)"))
        .andExpect(jsonPath("$.total.headcount").value(4)).andExpect(jsonPath("$.total.totalPayment").value(8420))
        .andExpect(jsonPath("$.total.totalDeduction").value(201)).andExpect(jsonPath("$.total.totalNet").value(8219));

    call(ledger("2026-11", "2026-12").param("departmentId", "10").param("employeeId", "1001")
        .param("runType", "REGULAR"), READ).andExpect(status().isOk())
        .andExpect(jsonPath("$.rows.length()").value(2)).andExpect(jsonPath("$.rows[0].employeeName").value("옛 이름"))
        .andExpect(jsonPath("$.rows[0].departmentName").value("옛 부서"))
        .andExpect(jsonPath("$.rows[1].departmentName").value("개발팀"))
        .andExpect(jsonPath("$.elements[0].name").value("-새 기본급"));
  }

  @Test
  void validatesPeriodLimitAndPermissionsBeforeDownloading() throws Exception {
    call(ledger("2025-12", "2026-12"), READ).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    call(ledger("2026-12", "2026-11"), READ).andExpect(status().isBadRequest());
    call(ledger("2026-13", "2026-12"), READ).andExpect(status().isBadRequest());
    call(get(REPORTS + "/ledger").param("toMonth", "2026-12"), READ).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("fromMonth"));
    call(ledger("2026-11", "2026-12"), READ).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("RESULT_TOO_LARGE"));
    call(export("2026-11", "2026-12"), EXPORT).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("RESULT_TOO_LARGE"));
    call(export("2026-12", "2026-12"), READ).andExpect(status().isForbidden());
    call(ledger("2026-12", "2026-12"), EXPORT).andExpect(status().isForbidden());
    assertThat(exportCount()).isZero();
  }

  @Test
  void comparesPreviousMonthAndYearIncludingZeroAndOneSidedEmployees() throws Exception {
    call(get(REPORTS + "/compare").param("baseMonth", "2026-12"), READ).andExpect(status().isOk())
        .andExpect(jsonPath("$.compareMonth").value("2026-11"))
        .andExpect(jsonPath("$.rows[0].base").value(6408)).andExpect(jsonPath("$.rows[0].compare").value(6400))
        .andExpect(jsonPath("$.rows[0].changeRate").value(0.13))
        .andExpect(jsonPath("$.rows[1].base").value(1001)).andExpect(jsonPath("$.rows[1].compare").value(0))
        .andExpect(jsonPath("$.rows[1].changeRate").isEmpty()).andExpect(jsonPath("$.rows[2].base").value(0))
        .andExpect(jsonPath("$.rows[2].compare").value(600)).andExpect(jsonPath("$.rows[2].changeRate").value(-100))
        .andExpect(jsonPath("$.rows[3].kind").value("DEDUCTION"))
        .andExpect(jsonPath("$.summary.base.headcount").value(4)).andExpect(jsonPath("$.summary.compare.headcount").value(2))
        .andExpect(jsonPath("$.summary.base.totalNet").value(8219)).andExpect(jsonPath("$.summary.diff").value(1319));
    call(get(REPORTS + "/compare").param("baseMonth", "2026-12").param("compareTo", "PREV_YEAR")
        .param("employeeId", "1001").param("runType", "REGULAR"), READ).andExpect(status().isOk())
        .andExpect(jsonPath("$.compareMonth").value("2025-12")).andExpect(jsonPath("$.summary.compare.totalNet").value(1000))
        .andExpect(jsonPath("$.summary.base.totalNet").value(6208)).andExpect(jsonPath("$.summary.diff").value(5208));
    call(get(REPORTS + "/compare").param("baseMonth", "2026-12").param("employeeId", "1003"), READ)
        .andExpect(status().isOk()).andExpect(jsonPath("$.summary.base.headcount").value(0))
        .andExpect(jsonPath("$.summary.base.totalNet").value(0)).andExpect(jsonPath("$.summary.compare.totalNet").value(500))
        .andExpect(jsonPath("$.rows.length()").value(1)).andExpect(jsonPath("$.rows[0].name").value("식대"));
  }

  @Test
  void annualTotalsSameEmployeeAcrossRunsAndUsesLastSnapshot() throws Exception {
    call(get(REPORTS + "/annual").param("year", "2026"), READ).andExpect(status().isOk())
        .andExpect(jsonPath("$.rows.length()").value(4))
        .andExpect(jsonPath("$.rows[0].employeeName").value("@김하늘"))
        .andExpect(jsonPath("$.rows[0].departmentName").value("개발팀"))
        .andExpect(jsonPath("$.rows[0].monthlyNet['2026-11']").value(6400))
        .andExpect(jsonPath("$.rows[0].monthlyNet['2026-12']").value(7209))
        .andExpect(jsonPath("$.rows[0].monthlyNet['2026-01']").doesNotExist())
        .andExpect(jsonPath("$.rows[0].totalNet").value(13609))
        .andExpect(jsonPath("$.total.totalPayment").value(15420))
        .andExpect(jsonPath("$.total.totalDeduction").value(301)).andExpect(jsonPath("$.total.totalNet").value(15119));
    call(get(REPORTS + "/annual").param("year", "2026").param("runType", "EXTRA").param("departmentId", "10")
        .param("employeeId", "1001"), READ).andExpect(status().isOk())
        .andExpect(jsonPath("$.rows.length()").value(1)).andExpect(jsonPath("$.total.totalNet").value(1001));
  }

  @Test
  void xlsxUsesSafeTextNumericAmountsAndWritesOneAuditRow() throws Exception {
    var request = export("2026-12", "2026-12").param("runType", "REGULAR").param("departmentId", "10")
        .param("employeeId", "1001");
    var response = call(request, EXPORT).andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
            org.hamcrest.Matchers.containsString("filename*=UTF-8''payroll-ledger-2026-12-2026-12.xlsx")))
        .andReturn().getResponse();
    try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
      assertThat(workbook.getNumberOfSheets()).isEqualTo(2);
      var ledger = workbook.getSheet("급여대장");
      assertThat(ledger.getRow(0).getCell(0).getStringCellValue()).isEqualTo("귀속월");
      assertThat(ledger.getRow(0).getCell(5).getStringCellValue()).isEqualTo("'-새 기본급");
      assertThat(ledger.getRow(0).getCell(9).getStringCellValue()).isEqualTo("실지급");
      var row = ledger.getRow(1);
      assertThat(row.getCell(1).getStringCellValue()).isEqualTo("'=12월 정기");
      assertThat(row.getCell(2).getStringCellValue()).isEqualTo("'+E1001");
      assertThat(row.getCell(3).getStringCellValue()).isEqualTo("'@김하늘");
      assertThat(row.getCell(5).getCellType()).isEqualTo(CellType.NUMERIC);
      assertThat(row.getCell(5).getCTCell().getV()).isEqualTo("6408");
      assertThat(row.getCell(5).getCellStyle().getDataFormatString()).isEqualTo("#,##0");
      assertThat(ledger.getRow(2).getCell(0).getStringCellValue()).isEqualTo("합계");
      assertThat(ledger.getRow(2).getCell(5).getCTCell().getV()).isEqualTo("6408");
      assertThat(ledger.getRow(2).getCell(9).getCTCell().getV()).isEqualTo("6208");
      var departments = workbook.getSheet("부서별 소계");
      assertThat(departments.getRow(0).getCell(1).getStringCellValue()).isEqualTo("인원");
      assertThat(departments.getRow(1).getCell(0).getStringCellValue()).isEqualTo("개발팀");
      assertThat(departments.getRow(1).getCell(1).getCTCell().getV()).isEqualTo("1");
    }
    assertThat(exportCount()).isEqualTo(1);
    assertThat(jdbc.queryForObject("""
        SELECT conditions = CAST(? AS jsonb) FROM payroll_export_logs
        WHERE tenant_id = ? AND exported_by = ? AND export_type = 'PAYROLL_LEDGER'
        """, Boolean.class,
        """
        {"fromMonth":"2026-12","toMonth":"2026-12","runType":"REGULAR","departmentId":10,"employeeId":1001}
        """, TENANT, ACTOR)).isTrue();
  }

  @Test
  void withholdsAttachmentWhenAuditInsertFails() throws Exception {
    doThrow(new DataIntegrityViolationException("test failure")).when(repository).recordExport(eq(TENANT), eq(ACTOR), any());
    call(export("2026-12", "2026-12"), EXPORT).andExpect(status().isInternalServerError())
        .andExpect(header().doesNotExist(HttpHeaders.CONTENT_DISPOSITION))
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    assertThat(exportCount()).isZero();
  }

  @Test
  void dashboardSeparatesConfirmedKpisFromCurrentTodoAndUsesDistinctEmployees() throws Exception {
    prepareAssignments();
    slip(regular, first, 1001, "SENT");
    slip(regular, second, 1002, "FAILED");
    slip(extra, extraLine, 1001, "READ");
    call(dashboard("2026-12"), DASHBOARD).andExpect(status().isOk())
        .andExpect(jsonPath("$.currentRun.runId").value(regular))
        .andExpect(jsonPath("$.currentRun.status").value("CONFIRMED"))
        .andExpect(jsonPath("$.kpi.totalLaborCost").value(8420))
        .andExpect(jsonPath("$.kpi.headcount").value(3))
        .andExpect(jsonPath("$.kpi.averagePay").value(2806))
        .andExpect(jsonPath("$.kpi.changeRate").value(20.29))
        .andExpect(jsonPath("$.trend.length()").value(12))
        .andExpect(jsonPath("$.trend[0].month").value("2026-01"))
        .andExpect(jsonPath("$.trend[0].totalLaborCost").isEmpty())
        .andExpect(jsonPath("$.trend[10].totalLaborCost").value(7000))
        .andExpect(jsonPath("$.trend[11].totalLaborCost").value(8420))
        .andExpect(jsonPath("$.byDepartment[0].departmentName").value("개발팀"))
        .andExpect(jsonPath("$.byDepartment[0].totalLaborCost").value(7409))
        .andExpect(jsonPath("$.byDepartment[0].ratio").value(88.0))
        .andExpect(jsonPath("$.byDepartment[1].ratio").value(11.9))
        .andExpect(jsonPath("$.todo.unassigned").value(2))
        .andExpect(jsonPath("$.todo.missingInfo").value(1))
        .andExpect(jsonPath("$.todo.warnings").isEmpty())
        .andExpect(jsonPath("$.todo.openRuns.length()").value(4))
        .andExpect(jsonPath("$.todo.openRuns[0].runId").value(pending))
        .andExpect(jsonPath("$.todo.openRuns[0].payslipNotSent").value(1))
        .andExpect(jsonPath("$.todo.openRuns[0].payslipUnread").value(0))
        .andExpect(jsonPath("$.todo.openRuns[1].runType").value("EXTRA"))
        .andExpect(jsonPath("$.todo.openRuns[1].payslipNotSent").value(0))
        .andExpect(jsonPath("$.todo.openRuns[1].payslipUnread").value(0))
        .andExpect(jsonPath("$.todo.openRuns[2].payslipNotSent").value(2))
        .andExpect(jsonPath("$.todo.openRuns[2].payslipUnread").value(1))
        .andExpect(jsonPath("$.todo.openRuns[3].payMonth").value("2025-12"));

    call(dashboard("2027-01"), DASHBOARD).andExpect(status().isOk())
        .andExpect(jsonPath("$.currentRun.status").value("REVIEW"))
        .andExpect(jsonPath("$.kpi.totalLaborCost").isEmpty()).andExpect(jsonPath("$.kpi.headcount").isEmpty())
        .andExpect(jsonPath("$.kpi.averagePay").isEmpty()).andExpect(jsonPath("$.kpi.changeRate").isEmpty())
        .andExpect(jsonPath("$.byDepartment").isEmpty()).andExpect(jsonPath("$.todo.openRuns.length()").value(4));
    call(get("/payroll/dashboard"), DASHBOARD).andExpect(status().isOk())
        .andExpect(jsonPath("$.month").value(YearMonth.now(ZoneId.of("Asia/Seoul")).toString()));
    call(dashboard("2026-12"), READ).andExpect(status().isForbidden());
  }

  @Test
  void dashboardPaginatesHrWithSameAuthenticationAndKeepsPartialResponseOnFailure() throws Exception {
    prepareAssignments();
    var filter = new EmployeeQueryPort.Filter(null, null, null);
    var fixtures = hr.list(TENANT, filter, 0, 200).content();
    doAnswer(invocation -> {
      assertThat(TenantContext.current().tenantId()).isEqualTo(TENANT);
      assertThat(TenantContext.current().userId()).isEqualTo(ACTOR.toString());
      return new EmployeeQueryPort.Page(fixtures.subList(0, 2), 0, 200, 5, 2);
    }).when(hr).list(TENANT, filter, 0, 200);
    doAnswer(invocation -> new EmployeeQueryPort.Page(fixtures.subList(2, 5), 1, 200, 5, 2))
        .when(hr).list(TENANT, filter, 1, 200);
    call(dashboard("2026-12"), DASHBOARD).andExpect(status().isOk())
        .andExpect(jsonPath("$.todo.unassigned").value(2)).andExpect(jsonPath("$.todo.missingInfo").value(1));

    doThrow(new ResourceAccessException("HR 대역 실패")).when(hr).list(TENANT, filter, 1, 200);
    expectDashboardWithHrWarning();
  }

  @Test
  void dashboardReturnsSqlResultsWhenHrExceedsThreeSeconds() throws Exception {
    var interrupted = new CountDownLatch(1);
    var wait = new CountDownLatch(1);
    doAnswer(invocation -> {
      try {
        wait.await(15, TimeUnit.SECONDS);
      } catch (InterruptedException failure) {
        interrupted.countDown();
        throw failure;
      }
      return new EmployeeQueryPort.Page(List.of(), 0, 200, 0, 0);
    }).when(hr).list(TENANT, new EmployeeQueryPort.Filter(null, null, null), 0, 200);
    try {
      expectDashboardWithHrWarning();
      assertThat(interrupted.await(2, TimeUnit.SECONDS)).isTrue();
    } finally {
      wait.countDown();
    }
  }

  private MockHttpServletRequestBuilder dashboard(String month) {
    return get("/payroll/dashboard").param("month", month);
  }

  private void expectDashboardWithHrWarning() throws Exception {
    call(dashboard("2026-12"), DASHBOARD).andExpect(status().isOk())
        .andExpect(jsonPath("$.kpi.totalLaborCost").value(8420))
        .andExpect(jsonPath("$.todo.openRuns.length()").value(4))
        .andExpect(jsonPath("$.todo.unassigned").isEmpty()).andExpect(jsonPath("$.todo.missingInfo").isEmpty())
        .andExpect(jsonPath("$.todo.warnings[0]").value("HR_UNAVAILABLE"));
  }

  private void prepareAssignments() {
    Long structure = jdbc.queryForObject("""
        INSERT INTO payroll_structures(tenant_id, name, pay_type, pay_day_rule)
        VALUES (?, '대시보드 배정 체계', 'MONTHLY', 'THIS_MONTH_25') RETURNING id
        """, Long.class, TENANT);
    assignment(structure, 1001, "Y", LocalDate.of(2026, 11, 1));
    assignment(structure, 1002, "Y", null);
    assignment(structure, 1005, "N", null);
    assignment(structure, 1006, "Y", null);
  }

  private void assignment(long structure, long employee, String pension, LocalDate acquired) {
    jdbc.update("""
        INSERT INTO payroll_assignments(tenant_id, employee_id, structure_id, input_mode, base_amount,
          start_date, pension_yn, health_yn, employment_yn, insurance_acquired_date)
        VALUES (?, ?, ?, 'MONTHLY', 3000000, DATE '2026-11-01', ?, 'N', 'N', ?)
        """, TENANT, employee, structure, pension, acquired);
  }

  private void slip(long run, long line, long employee, String status) {
    jdbc.update("""
        INSERT INTO payroll_payslips(tenant_id, run_id, line_id, slip_no, employee_id, snapshot, status)
        VALUES (?, ?, ?, ?, ?, '{}'::jsonb, ?)
        """, TENANT, run, line, "test-" + line, employee, status);
  }

  private MockHttpServletRequestBuilder ledger(String from, String to) {
    return get(REPORTS + "/ledger").param("fromMonth", from).param("toMonth", to);
  }

  private MockHttpServletRequestBuilder export(String from, String to) {
    return get(REPORTS + "/ledger.xlsx").param("fromMonth", from).param("toMonth", to);
  }

  private ResultActions call(MockHttpServletRequestBuilder request, String... privileges) throws Exception {
    return mvc.perform(request.header("Authorization", DB.tokenFor(TENANT, "tenant", ACTOR.toString(), privileges)));
  }

  private long exportCount() {
    return jdbc.queryForObject("SELECT count(*) FROM payroll_export_logs WHERE tenant_id = ?", Long.class, TENANT);
  }

  private long run(UUID tenant, String month, String type, String status, String name) {
    var period = YearMonth.parse(month);
    return jdbc.queryForObject("""
        INSERT INTO payroll_runs(tenant_id, name, pay_month, pay_date, period_from, period_to, status, run_type, extra_kind)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
        """, Long.class, tenant, name, month, period.atDay(25), period.atDay(1), period.atEndOfMonth(),
        status, type, "EXTRA".equals(type) ? "BONUS" : null);
  }

  private long line(UUID tenant, long run, long employee, String number, String name, Long department, String departmentName,
      boolean included, long payment, long deduction) {
    return jdbc.queryForObject("""
        INSERT INTO payroll_run_lines(tenant_id, run_id, employee_id, emp_no, employee_name, department_id,
          department_name, included_yn, total_payment, total_deduction, total_net)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
        """, Long.class, tenant, run, employee, number, name, department, departmentName, included ? "Y" : "N",
        payment, deduction, payment - deduction);
  }

  private void item(long line, String code, String name, String kind, int order, long amount, long calculated) {
    boolean edited = amount != calculated;
    jdbc.update("""
        INSERT INTO payroll_run_line_items(tenant_id, line_id, element_id, element_name, kind, taxable_yn, calculated_amount,
          amount, sort_order, edited_yn, edit_reason) VALUES (?, ?, ?, ?, ?, 'Y', ?, ?, ?, ?, ?)
        """, TENANT, line, element(code), name, kind, calculated, amount, order, edited ? "Y" : "N", edited ? "수기" : null);
  }

  private long element(String code) {
    return jdbc.queryForObject("SELECT id FROM payroll_elements WHERE tenant_id = ? AND code = ?", Long.class, TENANT, code);
  }
}

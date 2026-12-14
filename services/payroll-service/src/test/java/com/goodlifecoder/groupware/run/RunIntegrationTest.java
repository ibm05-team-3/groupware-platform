package com.goodlifecoder.groupware.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.goodlifecoder.groupware.attendance.LocalAttendanceAdapter;
import com.goodlifecoder.groupware.employee.EmployeeQueryPort.Employee;
import com.goodlifecoder.groupware.employee.LocalEmployeeAdapter;
import com.goodlifecoder.groupware.support.PayrollPostgresTestSupport;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.hamcrest.Matchers;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 기존 DDL·법정 기준과 로컬 HR 픽스처를 사용해 정산 화면의 요청부터 DB 변경까지 검증한다. */
@ActiveProfiles("local")
@SpringBootTest(properties = {
    "spring.config.location=classpath:/application.yaml", "spring.cloud.config.enabled=false",
    "spring.cloud.bus.enabled=false", "eureka.client.enabled=false",
    "spring.cloud.compatibility-verifier.enabled=false", "payroll.employee.source=local", "payroll.attendance.source=local"
})
class RunIntegrationTest {
  private static final String PATH = "/payroll/runs";
  private static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID ACTOR = UUID.fromString("33333333-3333-3333-3333-333333333333");
  private static final PayrollPostgresTestSupport DB = new PayrollPostgresTestSupport("gp37");
  private static final String[] PERMISSIONS = {"payroll:getRuns", "payroll:createRun", "payroll:editRun",
      "payroll:confirmRun", "payroll:previewCalculation", "payroll:issuePayslips", "payroll:getPayslips",
      "payroll:sendPayslips", "payroll:getMyPayslips", "payroll:getReports", "payroll:getDashboard"};
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired WebApplicationContext context;
  @Autowired JdbcTemplate jdbc;
  @MockitoSpyBean LocalEmployeeAdapter employees;
  @MockitoSpyBean LocalAttendanceAdapter attendance;
  private MockMvc mvc;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) throws Exception {
    DB.configure(properties, "03-seed.sql", "04-tax-table-2026-03-01.sql", "05-insurance-rates-2026-07.sql");
  }

  @AfterAll static void clean() throws Exception { DB.clean(); }

  @BeforeEach
  void setup() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    for (String table : List.of("payroll_payslip_deliveries", "payroll_payslips", "payroll_run_line_items", "payroll_run_step_logs", "payroll_run_lines",
        "payroll_runs", "payroll_assignment_items", "payroll_assignments", "payroll_structure_items", "payroll_structures")) {
      jdbc.update("DELETE FROM " + table + " WHERE tenant_id = ?", TENANT);
    }
  }

  @Test
  void createsWithDatesAndExcludesUnassignedAndLeave() throws Exception {
    long structure = structure("MONTHLY", 1, "THIS_MONTH_25", "Day one", "BASE_PAY");
    assignment(structure, 1001, "MONTHLY", 3000000);
    assignment(structure, 1005, "MONTHLY", 3000000);
    var first = create("2026-12", null).andExpect(status().isCreated())
        .andExpect(jsonPath("$.periodFrom").value("2026-12-01"))
        .andExpect(jsonPath("$.periodTo").value("2026-12-31"))
        .andExpect(jsonPath("$.payDate").value("2026-12-25"))
        .andExpect(jsonPath("$.summary.headcount").value(1))
        .andExpect(jsonPath("$.summary.warnings.unassigned").value(3))
        .andExpect(jsonPath("$.summary.warnings.attendanceMissing").value(1));
    long id = json(first).path("runId").asLong();
    assertThat(line(id, 1005).path("excludeReason").asString()).isEqualTo("휴직");
    assertThat(line(id, 1002).path("excludeReason").asString()).isEqualTo("미배정");
    assertThat(json(perform(get(path(id, "/lines")))).path("content").size()).isEqualTo(5);
    code(create("2026-12", structure), 409, "REGULAR_RUN_EXISTS");
    long other = structure("MONTHLY", 21, "NEXT_MONTH_05", "Day twenty-one", "BASE_PAY");
    create("2027-01", other).andExpect(status().isCreated())
        .andExpect(jsonPath("$.periodFrom").value("2026-12-21"))
        .andExpect(jsonPath("$.periodTo").value("2027-01-20"))
        .andExpect(jsonPath("$.payDate").value("2027-02-05"));
    perform(get(PATH).param("size", "1")).andExpect(jsonPath("$.content[0].payMonth").value("2027-01"))
        .andExpect(jsonPath("$.totalElements").value(2));
    code(send(PATH, Map.of("runType", "EXTRA", "payMonth", "2026-12")), 400, "VALIDATION_FAILED");
    code(send(PATH, Map.of("runType", "REGULAR", "payMonth", "2027-02", "structureId", other,
        "periodFrom", "2027-02-28", "periodTo", "2027-02-27")), 400, "PERIOD_INVALID");
  }

  @Test
  void requiresDatesForMixedStructuresAndReloadPreservesManualExclusion() throws Exception {
    long a = structure("MONTHLY", 1, "THIS_MONTH_25", "A", "BASE_PAY");
    long b = structure("MONTHLY", 1, "THIS_MONTH_25", "B", "BASE_PAY");
    assignment(a, 1001, "MONTHLY", 3000000);
    assignment(b, 1002, "MONTHLY", 3000000);
    code(create("2026-12", null), 400, "VALIDATION_FAILED")
        .andExpect(jsonPath("$.errors.length()").value(3));
    long run = json(send(PATH, Map.of("runType", "REGULAR", "payMonth", "2026-12", "payDate", "2026-12-23",
        "periodFrom", "2026-12-01", "periodTo", "2026-12-31")).andExpect(status().isCreated())
        .andExpect(jsonPath("$.structureId").isEmpty())).path("runId").asLong();
    changeLine(run, 1001, Map.of("included", false, "excludeReason", "담당 확인")).andExpect(status().isOk());
    var one = employees.findById(TENANT, 1001).orElseThrow();
    var newEmployee = new Employee(2001, null, null, null, "ACTIVE", null, null, null, null, null, null, null, null, null);
    doReturn(List.of(one, newEmployee)).when(employees).findOnDate(eq(TENANT), any(LocalDate.class));
    send(path(run, "/targets/reload"), Map.of()).andExpect(status().isOk())
        .andExpect(jsonPath("$.added").value(1)).andExpect(jsonPath("$.removed").value(4));
    assertThat(line(run, 1001).path("excludeReason").asString()).isEqualTo("담당 확인");
    assertThat(line(run, 2001).path("empNo").asString()).isEqualTo("-");
    assertThat(line(run, 2001).path("employeeName").asString()).isEqualTo("(정보 없음)");
  }

  @Test
  void checksStepsFieldsAndVersionsAndConfirmsAtomically() throws Exception {
    long structure = structure("MONTHLY", 1, "THIS_MONTH_25", "Stages", "BASE_PAY");
    assignment(structure, 1001, "MONTHLY", 3000000);
    long run = start(structure);
    code(send(path(run, "/confirm"), Map.of("version", 0)), 409, "STEP_ORDER_INVALID");
    code(changeLine(run, 1001, Map.of("workHours", 1)), 409, "STEP_LOCKED");
    code(changeLine(run, 1001, Map.of("included", false)), 400, "VALIDATION_FAILED")
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    code(changeLine(run, 1002, Map.of("included", true)), 400, "VALIDATION_FAILED")
        .andExpect(jsonPath("$.errors[0].code").value("ASSIGNMENT_REQUIRED"));
    code(send(path(run, "/steps/TARGET/lock"), Map.of("version", 3)), 409, "VERSION_CONFLICT");
    move(run, "TARGET", "lock", null).andExpect(jsonPath("$.status").value("ATTENDANCE"));
    code(move(run, "TARGET", "unlock", null), 400, "REASON_REQUIRED");
    move(run, "TARGET", "unlock", "대상 보완").andExpect(jsonPath("$.status").value("TARGET"));
    move(run, "TARGET", "lock", null).andExpect(status().isOk());
    code(changeLine(run, 1001, Map.of("workDays", 32)), 400, "VALIDATION_FAILED");
    code(changeLine(run, 1001, Map.of("workHours", 0.001)), 400, "VALIDATION_FAILED");
    code(changeLine(run, 1001, Map.of("included", true)), 409, "STEP_LOCKED");
    move(run, "ATTENDANCE", "lock", null).andExpect(jsonPath("$.summary.warnings.attendanceMissing").value(1));
    code(move(run, "REVIEW", "lock", null), 409, "STEP_ORDER_INVALID");
    code(confirm(run, false, null), 409, "UNRESOLVED_WARNINGS")
        .andExpect(jsonPath("$.warnings.attendanceMissing").value(1));
    code(confirm(run, true, null), 400, "REASON_REQUIRED");

    int version = version(run);
    doThrow(new ResourceAccessException("HR offline")).when(employees).findByIds(eq(TENANT), anyList());
    code(confirm(run, true, "근태 확인"), 503, "SERVICE_UNAVAILABLE");
    assertThat(version(run)).isEqualTo(version);
    assertThat(line(run, 1001).path("employeeName").asString()).isEqualTo("김하늘");
    var renamed = new Employee(1001, null, null, "확정 스냅샷", "ACTIVE", null, null,
        null, null, null, null, null, null, "20");
    doReturn(List.of(renamed)).when(employees).findByIds(eq(TENANT), anyList());
    confirm(run, true, "근태 확인").andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CONFIRMED"))
        .andExpect(jsonPath("$.stepLogs[4].step").value("CONFIRMED"))
        .andExpect(jsonPath("$.stepLogs[4].actedBy").value(ACTOR.toString()));
    assertThat(line(run, 1001).path("employeeName").asString()).isEqualTo("확정 스냅샷");
    assertThat(line(run, 1001).path("departmentName").asString()).isEqualTo("개발팀");
    for (String endpoint : List.of("/calculate", "/targets/reload", "/confirm", "/steps/ATTENDANCE/unlock", "/lines/batch")) {
      code(send(path(run, endpoint), Map.of("version", version(run))), 409, "RUN_ALREADY_CONFIRMED");
    }
    code(upload(run, "bad.txt", new byte[]{1}), 409, "RUN_ALREADY_CONFIRMED");
  }

  @Test
  void calculatesWithSharedPreviewMathAndRecalculatesUneditedStatutoryDeductions() throws Exception {
    long structure = structure("MONTHLY", 1, "THIS_MONTH_25", "Calculation", "BASE_PAY", "OVERTIME", "NIGHT", "HEALTH_INSURANCE");
    assignment(structure, 1001, "MONTHLY", 3000000);
    long run = start(structure);
    var preview = json(send("/payroll/calculations/preview", Map.of("structureId", structure, "inputMode", "MONTHLY",
        "baseAmount", 3000000, "startDate", "2026-12-01", "payMonth", "2026-12", "taxFamilyCount", 1,
        "taxChildCount", 0, "withholdingRate", 100, "items", List.of())).andExpect(status().isOk()));
    move(run, "TARGET", "lock", null).andExpect(status().isOk());
    move(run, "ATTENDANCE", "lock", null).andExpect(jsonPath("$.summary.totalNet").value(preview.path("netPay").asLong()));
    move(run, "ATTENDANCE", "unlock", "시간 입력").andExpect(status().isOk());
    changeLine(run, 1001, Map.of("workHours", 160, "overtimeHours", 10, "nightHours", 2)).andExpect(status().isOk());
    move(run, "ATTENDANCE", "lock", null).andExpect(jsonPath("$.summary.warnings.attendanceMissing").value(0));
    assertThat(item(run, "연장근로수당").path("amount").asLong()).isEqualTo(215310);
    assertThat(item(run, "야간근로수당").path("amount").asLong()).isEqualTo(14354);
    long base = element("BASE_PAY");
    code(changeLine(run, 1001, Map.of("items", List.of(Map.of("elementId", base, "amount", 3100000)))),
        400, "EDIT_REASON_REQUIRED");
    changeLine(run, 1001, Map.of("items", List.of(Map.of("elementId", base, "amount", 3100000, "editReason", "보완"))))
        .andExpect(status().isOk());
    assertThat(item(run, "건강보험").path("amount").asLong()).isEqualTo(119700);
    send(path(run, "/calculate"), Map.of("keepEdited", true)).andExpect(status().isOk());
    assertThat(item(run, "기본급").path("amount").asLong()).isEqualTo(3100000);
    assertThat(item(run, "기본급").path("editReason").asString()).isEqualTo("보완");
    send(path(run, "/calculate"), Map.of("keepEdited", false)).andExpect(status().isOk());
    assertThat(item(run, "기본급").path("amount").asLong()).isEqualTo(3000000);
    assertThat(item(run, "기본급").path("edited").asBoolean()).isFalse();
  }

  @Test
  void calculatesHourlyAndChecksMonthOverMonthWarningBoundary() throws Exception {
    long structure = structure("HOURLY", 1, "THIS_MONTH_25", "Hourly", "BASE_PAY");
    for (int i = 0; i < 4; i++) assignment(structure, 1001 + i, "HOURLY", List.of(10499, 10500, 9500, 8000).get(i));
    long previous = jdbc.queryForObject("""
        INSERT INTO payroll_runs(tenant_id, name, pay_month, pay_date, period_from, period_to, status, total_net)
        VALUES (?, '이전', '2026-11', DATE '2026-11-25', DATE '2026-11-01', DATE '2026-11-30', 'CONFIRMED', 30000)
        RETURNING id
        """, Long.class, TENANT);
    for (int i = 0; i < 3; i++) jdbc.update("""
        INSERT INTO payroll_run_lines(tenant_id, run_id, employee_id, emp_no, employee_name, total_net)
        VALUES (?, ?, ?, 'E', '직원', 10000)
        """, TENANT, previous, 1001 + i);
    long run = start(structure);
    move(run, "TARGET", "lock", null).andExpect(status().isOk());
    for (int i = 0; i < 4; i++) changeLine(run, 1001 + i, Map.of("workHours", 1)).andExpect(status().isOk());
    move(run, "ATTENDANCE", "lock", null).andExpect(jsonPath("$.summary.prevTotalNet").value(30000))
        .andExpect(jsonPath("$.summary.warnings.largeChange").value(2));
    for (int i = 0; i < 3; i++) {
      assertThat(line(run, 1001 + i).path("changeRate").decimalValue())
          .isEqualByComparingTo(List.of("4.99", "5.00", "-5.00").get(i));
    }
    assertThat(line(run, 1004).path("changeRate").isNull()).isTrue();
    assertThat(line(run, 1001).path("totalPayment").asLong()).isEqualTo(10499L);
    perform(get(path(run, "/lines")).param("onlyWarnings", "true").param("q", "E100"))
        .andExpect(jsonPath("$.content.length()").value(3));
  }

  @Test
  void readsAndWritesXlsxWithoutReplacingBlankCellsOrStoringInvalidRows() throws Exception {
    long structure = structure("MONTHLY", 1, "THIS_MONTH_25", "Workbook", "BASE_PAY");
    assignment(structure, 1001, "MONTHLY", 3000000);
    long run = start(structure);
    move(run, "TARGET", "lock", null).andExpect(status().isOk());
    changeLine(run, 1001, Map.of("workDays", 20, "workHours", 160)).andExpect(status().isOk());
    var sheet = perform(get(path(run, "/attendance/template.xlsx"))).andExpect(status().isOk()).andReturn().getResponse();
    assertThat(sheet.getHeader(HttpHeaders.CONTENT_DISPOSITION)).contains("filename*=", "attendance-2026-12.xlsx");
    try (var book = new XSSFWorkbook(new ByteArrayInputStream(sheet.getContentAsByteArray()))) {
      var first = book.getSheetAt(0);
      assertThat(book.getNumberOfSheets()).isEqualTo(1);
      assertThat(first.getRow(0).getCell(1).getStringCellValue()).isEqualTo("이름");
      assertThat(first.getLastRowNum()).isEqualTo(1);
      assertThat(first.getRow(1).getCell(3).getNumericCellValue()).isEqualTo(160);
    }

    for (var invalid : List.of(new Object[]{"E1002", "글자"}, new Object[]{"E1002", -1},
        new Object[]{"E1001", 1})) {
      var xlsx = workbook(new Object[]{"E1001", 10}, invalid);
      code(upload(run, "test.xlsx", xlsx), 400, "INVALID_EXCEL")
          .andExpect(jsonPath("$.errors[0].rowIndex").value(3));
      assertThat(line(run, 1001).path("overtimeHours").isNull()).isTrue();
    }
    code(upload(run, "test.csv", new byte[]{1}), 400, "INVALID_EXCEL");
    code(upload(run, "test.xlsx", new byte[5 * 1024 * 1024 + 1]), 400, "INVALID_EXCEL");
    upload(run, "test.xlsx", workbook(new Object[]{"E1001", 10.25}, new Object[]{"E1002", 1}, new Object[]{"E9999", 1}))
        .andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(1)).andExpect(jsonPath("$.skipped").value(1))
        .andExpect(jsonPath("$.notFound[0]").value("E9999"));
    assertThat(line(run, 1001).path("workHours").asLong()).isEqualTo(160);
    assertThat(line(run, 1001).path("overtimeHours").decimalValue()).isEqualByComparingTo("10.25");
  }

  @Test
  void importsForTheRunPeriodAndPreservesNightMissingAndExcludedLines() throws Exception {
    long structure = structure("MONTHLY", 16, "THIS_MONTH_25", "Attendance import", "BASE_PAY");
    assignment(structure, 1001, "MONTHLY", 3000000);
    assignment(structure, 1003, "MONTHLY", 3000000);
    assignment(structure, 1004, "MONTHLY", 3000000);
    long run = start(structure);
    move(run, "TARGET", "lock", null).andExpect(status().isOk());
    changeLine(run, 1001, Map.of("workDays", 7, "workHours", 14, "overtimeHours", 2,
        "nightHours", 4, "holidayHours", 6)).andExpect(status().isOk());
    changeLine(run, 1003, Map.of("workHours", 7, "holidayHours", 2)).andExpect(status().isOk());
    var importedBefore = line(run, 1001);
    var missingBefore = line(run, 1003);
    var excludedBefore = line(run, 1002);
    int previousVersion = version(run);
    assertThat(line(run, 1004).path("attendanceMissing").asBoolean()).isTrue();

    perform(post(path(run, "/attendance/import"))).andExpect(status().isOk())
        .andExpect(jsonPath("$.updated").value(2)).andExpect(jsonPath("$.skipped").value(2))
        .andExpect(jsonPath("$.missing.length()").value(1))
        .andExpect(jsonPath("$.missing[0].employeeId").value(1003))
        .andExpect(jsonPath("$.missing[0].empNo").value("E1003"))
        .andExpect(jsonPath("$.missing[0].employeeName").value("박나무"));
    verify(attendance).periodSummaries(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 12, 15), List.of(1001L, 1003L, 1004L));
    var updated = line(run, 1001);
    assertThat(updated.path("workDays").decimalValue()).isEqualByComparingTo("21");
    assertThat(updated.path("workHours").decimalValue()).isEqualByComparingTo("168.00");
    assertThat(updated.path("overtimeHours").decimalValue()).isEqualByComparingTo("10.50");
    assertThat(updated.path("holidayHours").decimalValue()).isEqualByComparingTo("0.00");
    assertThat(updated.path("nightHours").decimalValue()).isEqualByComparingTo("4");
    assertThat(line(run, 1004).path("attendanceMissing").asBoolean()).isFalse();
    assertThat(updated.path("version").asInt()).isEqualTo(importedBefore.path("version").asInt() + 1);
    assertThat(line(run, 1003)).isEqualTo(missingBefore);
    assertThat(line(run, 1002)).isEqualTo(excludedBefore);
    perform(get(path(run, ""))).andExpect(jsonPath("$.status").value("ATTENDANCE"))
        .andExpect(jsonPath("$.stepLogs.length()").value(1)).andExpect(jsonPath("$.version").value(previousVersion + 1))
        .andExpect(jsonPath("$.summary.warnings.attendanceMissing").value(0));
  }

  @Test
  void skipsAttendanceLookupForEmptyTargetsAndRejectsInvalidStatesAndTenants() throws Exception {
    long structure = structure("MONTHLY", 1, "THIS_MONTH_25", "Empty attendance import", "BASE_PAY");
    assignment(structure, 1001, "MONTHLY", 3000000);
    long run = start(structure);
    String url = path(run, "/attendance/import");
    code(perform(post(url)), 409, "STEP_LOCKED");
    var outsider = DB.tokenFor(UUID.randomUUID(), "tenant", ACTOR.toString(), PERMISSIONS);
    code(mvc.perform(post(url).header("Authorization", outsider)), 404, "RESOURCE_NOT_FOUND");
    var noPermission = DB.tokenFor(TENANT, "tenant", ACTOR.toString(), "payroll:getRuns");
    code(mvc.perform(post(url).header("Authorization", noPermission)), 403, "ACCESS_DENIED");
    long extra = json(extra("2026-12", "2026-12-25", element("BASE_PAY")).andExpect(status().isCreated()))
        .path("runId").asLong();
    code(perform(post(path(extra, "/attendance/import"))), 409, "NOT_SUPPORTED_FOR_EXTRA");

    changeLine(run, 1001, Map.of("included", false, "excludeReason", "테스트 제외")).andExpect(status().isOk());
    move(run, "TARGET", "lock", null).andExpect(status().isOk());
    int before = version(run);
    perform(post(url)).andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(0))
        .andExpect(jsonPath("$.skipped").value(5)).andExpect(jsonPath("$.missing").isEmpty());
    assertThat(version(run)).isEqualTo(before);
    move(run, "ATTENDANCE", "lock", null).andExpect(status().isOk());
    code(perform(post(url)), 409, "STEP_LOCKED");
    confirm(run, true, "근태 대상 없음").andExpect(status().isOk());
    code(perform(post(url)), 409, "RUN_ALREADY_CONFIRMED");
    verifyNoInteractions(attendance);
  }

  @Test
  void rejectsStaleImportWhenAnotherRequestSavesDuringAttendanceLookup() throws Exception {
    long structure = structure("MONTHLY", 1, "THIS_MONTH_25", "Concurrent attendance import", "BASE_PAY");
    assignment(structure, 1001, "MONTHLY", 3000000);
    long run = start(structure);
    move(run, "TARGET", "lock", null).andExpect(status().isOk());
    try (var pool = Executors.newSingleThreadExecutor()) {
      doAnswer(call -> {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        pool.submit(() -> changeLine(run, 1001, Map.of("workHours", 7, "nightHours", 2))
            .andExpect(status().isOk())).get(5, TimeUnit.SECONDS);
        return call.callRealMethod();
      }).when(attendance).periodSummaries(any(), any(), anyList());
      code(perform(post(path(run, "/attendance/import"))), 409, "VERSION_CONFLICT");
    }
    var saved = line(run, 1001);
    assertThat(saved.path("workHours").decimalValue()).isEqualByComparingTo("7");
    assertThat(saved.path("nightHours").decimalValue()).isEqualByComparingTo("2");
  }

  @Test
  void leavesRunAndLinesUnchangedWhenAutomaticCalculationLacksRules() throws Exception {
    long structure = structure("MONTHLY", 1, "THIS_MONTH_25", "Missing rules", "BASE_PAY", "INCOME_TAX");
    assignment(structure, 1001, "MONTHLY", 3000000);
    long run = json(send(PATH, Map.of("runType", "REGULAR", "payMonth", "2026-12", "structureId", structure,
        "payDate", "2026-02-25")).andExpect(status().isCreated())).path("runId").asLong();
    move(run, "TARGET", "lock", null).andExpect(status().isOk());
    int previous = version(run);
    code(move(run, "ATTENDANCE", "lock", null), 400, "RULE_NOT_FOUND");
    perform(get(path(run, ""))).andExpect(jsonPath("$.status").value("ATTENDANCE"))
        .andExpect(jsonPath("$.stepLogs.length()").value(1)).andExpect(jsonPath("$.version").value(previous));
    assertThat(line(run, 1001).path("items").isEmpty()).isTrue();
  }

  @Test
  void keepsOtherTenantsAndUnauthorizedUsersOutAndSerializesTransitions() throws Exception {
    long structure = structure("MONTHLY", 1, "THIS_MONTH_25", "Permissions", "BASE_PAY");
    assignment(structure, 1001, "MONTHLY", 3000000);
    long run = start(structure);
    String outsider = DB.tokenFor(UUID.randomUUID(), "tenant", ACTOR.toString(), PERMISSIONS);
    code(mvc.perform(get(path(run, "")).header("Authorization", outsider)), 404, "RESOURCE_NOT_FOUND");
    code(mvc.perform(get(PATH).header("Authorization", DB.tokenFor(TENANT, "tenant", ACTOR.toString()))),
        403, "ACCESS_DENIED");
    code(mvc.perform(get(PATH)), 401, "AUTHENTICATION_REQUIRED");
    var foreign = json(perform(get(PATH).param("page", "1").param("size", "1")));
    assertThat(foreign.path("content").isEmpty()).isTrue();

    try (var pool = Executors.newFixedThreadPool(2)) {
      Callable<Integer> lock = () -> send(path(run, "/steps/TARGET/lock"), Map.of("version", 0))
          .andReturn().getResponse().getStatus();
      var results = pool.invokeAll(List.of(lock, lock));
      assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(200, 409);
    }
    perform(get(path(run, ""))).andExpect(jsonPath("$.stepLogs.length()").value(1));
  }

  @Test
  void extraValidatesFieldsAndTenantAndAllocatesNames() throws Exception {
    assignment(structure("MONTHLY", 21, "NEXT_MONTH_05", "Extra", "BASE_PAY"), 1001, "MONTHLY", 3_000_000);
    code(send(PATH, Map.of("runType", "EXTRA", "payMonth", "2026-12")), 400, "VALIDATION_FAILED")
        .andExpect(jsonPath("$.errors[*].field", Matchers.contains("extraKind", "payDate", "elementIds")));
    code(send(PATH, Map.of("runType", "REGULAR", "payMonth", "2026-12", "extraKind", "BONUS",
        "elementIds", List.of(element("BASE_PAY")))), 400, "VALIDATION_FAILED");
    code(extra("2026-12", "2026-12-25", element("BASE_PAY"), element("INCOME_TAX")), 400, "VALIDATION_FAILED")
        .andExpect(jsonPath("$.errors[0].code").value("PAYMENT_ONLY"));
    code(extra("2026-12", "2026-12-25", element("BASE_PAY"), element("BASE_PAY")), 400, "VALIDATION_FAILED");
    code(extra("2026-12", "2026-12-25", Long.MAX_VALUE), 400, "VALIDATION_FAILED");
    long other = jdbc.queryForObject("""
        INSERT INTO payroll_elements(tenant_id, code, name, kind, category, calc_type)
        VALUES (?, 'OTHER', 'Other company', 'PAYMENT', 'FIXED', 'FIXED') RETURNING id
        """, Long.class, UUID.randomUUID());
    code(extra("2026-12", "2026-12-25", other), 400, "VALIDATION_FAILED");
    long empty = structure("MONTHLY", 1, "THIS_MONTH_25", "No employees", "BASE_PAY");
    code(send(PATH, Map.of("runType", "EXTRA", "extraKind", "BONUS", "payMonth", "2026-12",
        "payDate", "2026-12-25", "elementIds", List.of(element("BASE_PAY")), "structureId", empty)), 400, "VALIDATION_FAILED")
        .andExpect(jsonPath("$.errors[0].field").value("targets"));

    var created = extra("2026-12", "2026-12-25", element("OVERTIME")).andExpect(status().isCreated())
        .andExpect(jsonPath("$.name").value("2026-12 상여"))
        .andExpect(jsonPath("$.periodFrom").value("2026-12-01"))
        .andExpect(jsonPath("$.periodTo").value("2026-12-31"))
        .andExpect(jsonPath("$.elements.length()").value(4));
    long id = json(created).path("runId").asLong();
    assertThat(item(id, "연장근로수당").path("calcDetail").asString()).isEqualTo("담당자 입력");
    assertThat(line(id, 1002).path("excludeReason").asString()).isEqualTo("미배정");
    extra("2026-12", "2026-12-25", element("MEAL")).andExpect(status().isCreated())
        .andExpect(jsonPath("$.name").value("2026-12 상여 (2)"));
    perform(get(PATH).param("runType", "EXTRA")).andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[0].extraKind").value("BONUS"));
    code(send(path(id, "/targets/reload"), Map.of()), 409, "NOT_SUPPORTED_FOR_EXTRA");
  }

  @Test
  void extraCalculatesPreviewBasisAndPreservesInputWithoutAttendance() throws Exception {
    assignment(structure("MONTHLY", 1, "THIS_MONTH_25", "Preview", "BASE_PAY"), 1001, "MONTHLY", 3_000_000);
    long overtime = element("OVERTIME");
    long meal = element("MEAL");
    long id = json(extra("2026-12", "2026-12-25", overtime, meal)).path("runId").asLong();
    code(move(id, "ATTENDANCE", "lock", null), 409, "STEP_ORDER_INVALID");
    move(id, "TARGET", "lock", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REVIEW"))
        .andExpect(jsonPath("$.summary.warnings.amountMissing").value(1))
        .andExpect(jsonPath("$.summary.prevTotalNet").value(Matchers.nullValue()));
    code(move(id, "ATTENDANCE", "unlock", "단계 확인"), 409, "STEP_ORDER_INVALID");
    code(confirm(id, false, null), 409, "UNRESOLVED_WARNINGS")
        .andExpect(jsonPath("$.warnings.amountMissing").value(1));
    code(confirm(id, true, null), 400, "REASON_REQUIRED");
    code(changeLine(id, 1001, amounts(element("BASE_PAY"), 1)), 400, "VALIDATION_FAILED");
    code(changeLine(id, 1001, amounts(overtime, -1)), 400, "VALIDATION_FAILED");
    changeLine(id, 1001, Map.of("items", List.of(Map.of("elementId", overtime, "amount", 1_000_000),
        Map.of("elementId", meal, "amount", 500_000)))).andExpect(status().isOk());
    assertThat(item(id, "고용보험").path("amount").asLong()).isEqualTo(9_000);
    assertThat(item(id, "소득세").path("amount").asLong()).isEqualTo(121_610);
    assertThat(item(id, "지방소득세").path("amount").asLong()).isEqualTo(12_160);
    assertThat(item(id, "연장근로수당").path("edited").asBoolean()).isFalse();
    assertThat(line(id, 1001).path("items").size()).isEqualTo(5);
    assertThat(line(id, 1001).path("attendanceMissing").asBoolean()).isFalse();
    assertThat(line(id, 1001).path("changeRate").isNull()).isTrue();
    code(changeLine(id, 1001, amounts(element("INCOME_TAX"), 1_000)), 400, "EDIT_REASON_REQUIRED");
    changeLine(id, 1001, Map.of("items", List.of(Map.of("elementId", element("INCOME_TAX"), "amount", 1_000,
        "editReason", "검토 반영")))).andExpect(status().isOk());
    send(path(id, "/calculate"), Map.of("keepEdited", true)).andExpect(status().isOk());
    assertThat(item(id, "소득세").path("amount").asLong()).isEqualTo(1_000);
    send(path(id, "/calculate"), Map.of("keepEdited", false)).andExpect(status().isOk());
    assertThat(item(id, "소득세").path("amount").asLong()).isEqualTo(121_610);
    move(id, "TARGET", "unlock", "대상 재검토").andExpect(jsonPath("$.status").value("TARGET"));
    move(id, "TARGET", "lock", null).andExpect(jsonPath("$.status").value("REVIEW"));
    assertThat(item(id, "연장근로수당").path("amount").asLong()).isEqualTo(1_000_000);
    assertThat(item(id, "식대").path("amount").asLong()).isEqualTo(500_000);

    long zero = json(extra("2026-12", "2026-12-25", overtime)).path("runId").asLong();
    move(zero, "TARGET", "lock", null).andExpect(status().isOk());
    confirm(zero, true, "지급 대상 없음 확인").andExpect(jsonPath("$.status").value("CONFIRMED"));
    long noRule = json(extra("2026-12", "2026-02-25", overtime)).path("runId").asLong();
    code(move(noRule, "TARGET", "lock", null), 400, "RULE_NOT_FOUND");
    perform(get(path(noRule, ""))).andExpect(jsonPath("$.status").value("TARGET"))
        .andExpect(jsonPath("$.stepLogs").isEmpty());
  }

  @Test
  void extraUsesConfirmedRegularAndFlowsToReportsDashboardAndMyPayslips() throws Exception {
    long structure = structure("MONTHLY", 1, "THIS_MONTH_25", "Regular", "BASE_PAY");
    assignment(structure, 1001, "MONTHLY", 4_000_000);
    long regular = start(structure);
    move(regular, "TARGET", "lock", null).andExpect(status().isOk());
    changeLine(regular, 1001, Map.of("workDays", 20)).andExpect(status().isOk());
    move(regular, "ATTENDANCE", "lock", null).andExpect(status().isOk());
    confirm(regular, false, null).andExpect(status().isOk());
    jdbc.update("UPDATE payroll_assignments SET base_amount = 3000000 WHERE tenant_id = ? AND employee_id = 1001", TENANT);

    long overtime = element("OVERTIME");
    long id = json(extra("2026-12", "2026-12-25", overtime)).path("runId").asLong();
    move(id, "TARGET", "lock", null).andExpect(status().isOk());
    changeLine(id, 1001, amounts(overtime, 1_000_000)).andExpect(status().isOk());
    assertThat(item(id, "소득세").path("amount").asLong()).isEqualTo(139_510);
    confirm(id, false, null).andExpect(status().isOk());
    perform(get("/payroll/reports/ledger").param("fromMonth", "2026-12").param("toMonth", "2026-12"))
        .andExpect(jsonPath("$.total.totalPayment").value(5_000_000))
        .andExpect(jsonPath("$.rows[1].runType").value("EXTRA"))
        .andExpect(jsonPath("$.rows[1].runName").value("2026-12 상여"));
    perform(get("/payroll/reports/compare").param("baseMonth", "2026-12"))
        .andExpect(jsonPath("$.summary.base.totalPayment").value(5_000_000));
    perform(get("/payroll/reports/annual").param("year", "2026"))
        .andExpect(jsonPath("$.rows[0].monthlyNet['2026-12']").value(4_837_540));
    perform(get("/payroll/dashboard").param("month", "2026-12"))
        .andExpect(jsonPath("$.currentRun.runId").value(regular))
        .andExpect(jsonPath("$.kpi.totalLaborCost").value(5_000_000))
        .andExpect(jsonPath("$.kpi.headcount").value(1))
        .andExpect(jsonPath("$.trend[11].totalLaborCost").value(5_000_000))
        .andExpect(jsonPath("$.byDepartment[0].totalLaborCost").value(5_000_000))
        .andExpect(jsonPath("$.todo.openRuns[?(@.runType == 'EXTRA')].runId", Matchers.contains((int) id)));

    long nextRegular = json(create("2027-01", structure)).path("runId").asLong();
    perform(get(path(nextRegular, ""))).andExpect(jsonPath("$.summary.prevTotalNet").value(4_000_000));
    move(nextRegular, "TARGET", "lock", null).andExpect(status().isOk());
    changeLine(nextRegular, 1001, Map.of("workDays", 20)).andExpect(status().isOk());
    move(nextRegular, "ATTENDANCE", "lock", null).andExpect(status().isOk());
    assertThat(line(nextRegular, 1001).path("changeRate").decimalValue()).isEqualByComparingTo("-25");
    // 시간 항목에 계산 근거가 없어도 입력 방식인 추가 급여의 발급에는 영향이 없다.
    jdbc.update("""
        UPDATE payroll_run_line_items SET calc_detail = NULL WHERE tenant_id = ? AND element_id = ?
          AND line_id IN (SELECT id FROM payroll_run_lines WHERE tenant_id = ? AND run_id = ?)
        """, TENANT, overtime, TENANT, id);
    perform(post(path(id, "/payslips"))).andExpect(status().isOk()).andExpect(jsonPath("$.issued").value(1));
    var page = json(perform(get("/payroll/payslips").param("runType", "EXTRA")));
    long slip = page.path("content").path(0).path("payslipId").asLong();
    assertThat(page.path("content").path(0).path("slipNo").asString()).isEqualTo("2026-12-E-000001");
    perform(get("/payroll/payslips/" + slip)).andExpect(jsonPath("$.extraKind").value("BONUS"))
        .andExpect(jsonPath("$.runName").value("2026-12 상여"))
        .andExpect(jsonPath("$.attendance").value(Matchers.nullValue()));
    send("/payroll/payslips/send", Map.of("payslipIds", List.of(slip), "channels", List.of("APP")))
        .andExpect(status().isOk());
    perform(get("/payroll/my-payslips").param("year", "2026"))
        .andExpect(jsonPath("$.content[0].extraKind").value("BONUS"))
        .andExpect(jsonPath("$.content[0].runType").value("EXTRA"));
    perform(get(path(id, ""))).andExpect(jsonPath("$.status").value("SENT"));
  }

  @Test
  void parallelExtraRunsShareNameAndPayslipSequences() throws Exception {
    assignment(structure("MONTHLY", 1, "THIS_MONTH_25", "Parallel", "BASE_PAY"), 1001, "MONTHLY", 3_000_000);
    long payment = element("BASE_PAY");
    try (var pool = Executors.newFixedThreadPool(2)) {
      Callable<JsonNode> create = () -> json(extra("2026-12", "2026-12-25", payment).andExpect(status().isCreated()));
      var created = pool.invokeAll(List.of(create, create));
      var first = created.get(0).get();
      var second = created.get(1).get();
      assertThat(List.of(first.path("name").asString(), second.path("name").asString()))
          .containsExactlyInAnyOrder("2026-12 상여", "2026-12 상여 (2)");
      for (var result : List.of(first, second)) {
        long id = result.path("runId").asLong();
        move(id, "TARGET", "lock", null).andExpect(status().isOk());
        confirm(id, true, "검증용 0원 확정").andExpect(status().isOk());
      }
      Callable<Void> issueFirst = () -> { issue(first.path("runId").asLong()); return null; };
      Callable<Void> issueSecond = () -> { issue(second.path("runId").asLong()); return null; };
      for (var result : pool.invokeAll(List.of(issueFirst, issueSecond))) result.get();
    }
    perform(get("/payroll/payslips").param("runType", "EXTRA"))
        .andExpect(jsonPath("$.content[*].slipNo", Matchers.containsInAnyOrder("2026-12-E-000001", "2026-12-E-000002")));
  }

  private void issue(long run) throws Exception {
    perform(post(path(run, "/payslips"))).andExpect(status().isOk()).andExpect(jsonPath("$.issued").value(1));
  }

  @Test
  void onlyUnconfirmedExtraCanBeDeletedWithCurrentVersionAndTenant() throws Exception {
    long structure = structure("MONTHLY", 1, "THIS_MONTH_25", "Delete", "BASE_PAY");
    assignment(structure, 1001, "MONTHLY", 3_000_000);
    long regular = start(structure);
    code(perform(delete(path(regular, "")).param("version", "0")), 409, "RUN_NOT_DELETABLE");
    long target = json(extra("2026-12", "2026-12-25", element("BASE_PAY"))).path("runId").asLong();
    mvc.perform(delete(path(target, "")).param("version", "0").header("Authorization",
        DB.tokenFor(UUID.randomUUID(), "tenant", ACTOR.toString(), "payroll:editRun"))).andExpect(status().isNotFound());
    code(perform(delete(path(target, "")).param("version", "42")), 409, "VERSION_CONFLICT");
    perform(delete(path(target, "")).param("version", String.valueOf(version(target)))).andExpect(status().isNoContent());
    perform(get(path(target, ""))).andExpect(status().isNotFound());
    long review = json(extra("2026-12", "2026-12-25", element("BASE_PAY"))).path("runId").asLong();
    move(review, "TARGET", "lock", null).andExpect(status().isOk());
    perform(delete(path(review, "")).param("version", String.valueOf(version(review)))).andExpect(status().isNoContent());
    assertThat(jdbc.queryForObject("SELECT count(*) FROM payroll_run_step_logs WHERE tenant_id=? AND run_id=?",
        Long.class, TENANT, review)).isZero();
    long confirmed = json(extra("2026-12", "2026-12-25", element("BASE_PAY"))).path("runId").asLong();
    move(confirmed, "TARGET", "lock", null).andExpect(status().isOk());
    confirm(confirmed, true, "검증용 0원 확정").andExpect(status().isOk());
    code(perform(delete(path(confirmed, "")).param("version", String.valueOf(version(confirmed)))), 409, "RUN_NOT_DELETABLE");
  }

  private ResultActions extra(String month, String date, Long... elements) throws Exception {
    return send(PATH, Map.of("runType", "EXTRA", "extraKind", "BONUS", "payMonth", month,
        "payDate", date, "elementIds", List.of(elements)));
  }

  private Map<String, Object> amounts(long element, long amount) {
    return Map.of("items", List.of(Map.of("elementId", element, "amount", amount)));
  }

  private long structure(String type, int day, String payday, String name, String... elements) {
    long id = jdbc.queryForObject("""
        INSERT INTO payroll_structures(tenant_id, name, pay_type, pay_day_rule, period_start_day)
        VALUES (?, ?, ?, ?, ?) RETURNING id
        """, Long.class, TENANT, name, type, payday, day);
    for (String code : elements) jdbc.update("""
        INSERT INTO payroll_structure_items(tenant_id, structure_id, element_id)
        VALUES (?, ?, ?)
        """, TENANT, id, element(code));
    return id;
  }

  private long element(String code) {
    return jdbc.queryForObject("SELECT id FROM payroll_elements WHERE tenant_id = ? AND code = ?", Long.class, TENANT, code);
  }

  private void assignment(long structure, long employee, String mode, long amount) {
    jdbc.update("""
        INSERT INTO payroll_assignments(tenant_id, structure_id, employee_id, input_mode, base_amount, start_date)
        VALUES (?, ?, ?, ?, ?, DATE '2026-10-01')
        """, TENANT, structure, employee, mode, amount);
  }

  private long start(long structure) throws Exception {
    return json(create("2026-12", structure).andExpect(status().isCreated())).path("runId").asLong();
  }

  private ResultActions create(String month, Long structure) throws Exception {
    return send(PATH, structure == null ? Map.of("runType", "REGULAR", "payMonth", month)
        : Map.of("runType", "REGULAR", "payMonth", month, "structureId", structure));
  }

  private ResultActions move(long run, String step, String action, String reason) throws Exception {
    return send(path(run, "/steps/" + step + "/" + action), reason == null ? Map.of("version", version(run))
        : Map.of("version", version(run), "reason", reason));
  }

  private ResultActions confirm(long run, boolean force, String reason) throws Exception {
    return send(path(run, "/confirm"), reason == null ? Map.of("version", version(run), "force", force)
        : Map.of("version", version(run), "force", force, "reason", reason));
  }

  private ResultActions changeLine(long run, long employee, Map<String, Object> fields) throws Exception {
    var line = line(run, employee);
    var row = new java.util.LinkedHashMap<>(fields);
    row.put("rowStatus", "U");
    row.put("id", line.path("lineId").asLong());
    row.put("version", line.path("version").asInt());
    return send(path(run, "/lines/batch"), Map.of("rows", List.of(row)));
  }

  private JsonNode line(long run, long employee) throws Exception {
    for (var row : json(perform(get(path(run, "/lines")).param("step", "REVIEW"))).path("content")) {
      if (row.path("employeeId").asLong() == employee) return row;
    }
    throw new AssertionError("정산 줄 없음");
  }

  private JsonNode item(long run, String name) throws Exception {
    for (var row : line(run, 1001).path("items")) {
      if (name.equals(row.path("name").asString())) return row;
    }
    throw new AssertionError("정산 항목 없음");
  }

  private int version(long run) throws Exception {
    return json(perform(get(path(run, "")))).path("version").asInt();
  }

  private ResultActions perform(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
    return mvc.perform(request.header("Authorization", DB.tokenFor(TENANT, "tenant", ACTOR.toString(), PERMISSIONS)));
  }

  private ResultActions send(String path, Object payload) throws Exception {
    return perform(post(path).contentType("application/json").content(JSON.writeValueAsBytes(payload)));
  }

  private ResultActions upload(long run, String name, byte[] content) throws Exception {
    return perform(multipart(path(run, "/attendance/upload")).file(new MockMultipartFile("file", name, null, content)));
  }

  private byte[] workbook(Object[]... data) throws Exception {
    try (var book = new XSSFWorkbook(); var bytes = new ByteArrayOutputStream()) {
      var sheet = book.createSheet();
      var header = sheet.createRow(0);
      var labels = List.of("사번", "이름", "근무일", "근무시간", "연장", "야간", "휴일");
      for (int i = 0; i < labels.size(); i++) header.createCell(i).setCellValue(labels.get(i));
      for (int i = 0; i < data.length; i++) {
        var row = sheet.createRow(i + 1);
        row.createCell(0).setCellValue((String) data[i][0]);
        if (data[i][1] instanceof Number n) row.createCell(4).setCellValue(n.doubleValue());
        else row.createCell(4).setCellValue((String) data[i][1]);
      }
      book.write(bytes);
      return bytes.toByteArray();
    }
  }

  private ResultActions code(ResultActions response, int expected, String code) throws Exception {
    return response.andExpect(status().is(expected)).andExpect(jsonPath("$.code").value(code));
  }

  private JsonNode json(ResultActions response) throws Exception {
    return JSON.readTree(response.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
  }

  private String path(long run, String suffix) { return PATH + "/" + run + suffix; }
}

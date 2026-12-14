package com.goodlifecoder.groupware.rule;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.goodlifecoder.groupware.support.PayrollPostgresTestSupport;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

/** 그대로 둔 02~05 SQL을 임시 PostgreSQL 스키마에 적용하고 실제 급여 HTTP 계약을 검증한다. */
@SpringBootTest(properties = {
    "spring.config.location=classpath:/application.yaml", "spring.cloud.config.enabled=false",
    "spring.cloud.bus.enabled=false", "eureka.client.enabled=false", "spring.cloud.compatibility-verifier.enabled=false"
})
class RuleIntegrationTest {
  private static final String RULES = "/payroll";
  private static final String WITHHOLDING = RULES + "/calculations/withholding-preview";
  private static final String PREVIEW = RULES + "/calculations/preview";
  private static final String PLATFORM = "/platform/payroll";
  private static final String UPLOAD = PLATFORM + "/tax-tables";
  private static final String BATCH = PLATFORM + "/insurance-rates/batch";
  private static final String READ = "payroll:getTaxTables";
  private static final String CALCULATE = "payroll:previewCalculation";
  private static final String MANAGE = "payroll:manageTaxTables";
  private static final UUID SEED_TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final PayrollPostgresTestSupport DB = new PayrollPostgresTestSupport("gp36");

  @Autowired WebApplicationContext context;
  @Autowired RuleRepository rules;
  @Autowired JdbcTemplate jdbc;
  private MockMvc mvc;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) throws Exception {
    DB.configure(properties, "03-seed.sql", "04-tax-table-2026-03-01.sql", "05-insurance-rates-2026-07.sql");
  }

  @AfterAll
  static void clean() throws Exception { DB.clean(); }

  @BeforeEach
  void setup() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  static Stream<RuleTestCases.TaxCase> tax() { return RuleTestCases.tax(); }
  static Stream<RuleTestCases.InsuranceCase> insurance() { return RuleTestCases.insurance(); }

  @ParameterizedTest(name = "{0} PostgreSQL 세액")
  @MethodSource("tax")
  void taxAnswers(RuleTestCases.TaxCase data) throws Exception {
    RuleCalculatorTest.verifyTax(data, rules.snapshot(RuleTestCases.DECEMBER_PAYDAY, true));
    if (data.children() < data.family()) {
      tenant(body(post(WITHHOLDING), withholding(data.amount(), data.family(), data.children(),
          data.ratio(), "2026-12-25"))).andExpect(status().isOk())
          .andExpect(jsonPath("$.incomeTax").value(data.income()))
          .andExpect(jsonPath("$.localIncomeTax").value(data.local()));
    }
  }

  @ParameterizedTest(name = "{0} PostgreSQL 보험")
  @MethodSource("insurance")
  void insuranceAnswers(RuleTestCases.InsuranceCase data) {
    RuleCalculatorTest.verifyInsurance(data, rules.snapshot(data.date(), false));
  }

  @Test
  void t17MissingTableAndInvalidWithholdingFields() throws Exception {
    problem(tenant(body(post(WITHHOLDING), withholding(3_000_000, 1, 0, 100, "2026-02-25"))),
        400, "RULE_NOT_FOUND").andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("간이세액표")));
    var invalid = tenant(body(post(WITHHOLDING), Map.of("taxableAmount", -1, "taxFamilyCount", 0,
        "taxChildCount", -1, "withholdingRate", 90)));
    problem(invalid, 400, "VALIDATION_FAILED");
    for (String field : List.of("taxableAmount", "taxFamilyCount", "taxChildCount", "withholdingRate", "payDate")) {
      invalid.andExpect(jsonPath("$.errors[*].field", hasItem(field)));
    }
    problem(tenant(body(post(WITHHOLDING), withholding(3_000_000, 1, 3, 100, "2026-12-25"))),
        400, "VALIDATION_FAILED").andExpect(jsonPath("$.errors[0].field").value("taxChildCount"));
  }

  @Test
  void readsSeededRulesAndCalculationBasis() throws Exception {
    tenant(get(RULES + "/tax-tables")).andExpect(status().isOk())
        .andExpect(jsonPath("$.effectiveDate").value("2026-03-01"))
        .andExpect(jsonPath("$.content.length()").value(647)).andExpect(jsonPath("$.formulas.length()").value(6));
    tenant(get(RULES + "/tax-tables").param("salaryFrom", "3000").param("salaryTo", "3019"))
        .andExpect(jsonPath("$.content.length()").value(1)).andExpect(jsonPath("$.content[0].taxByFamily[0]").value(74350));
    tenant(get(RULES + "/tax-tables").param("salaryFrom", "10000").param("salaryTo", "10000"))
        .andExpect(jsonPath("$.content[0].salaryTo").value(10001));
    tenant(get(RULES + "/tax-tables/versions")).andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].rows").value(647));
    tenant(get(RULES + "/child-deductions")).andExpect(jsonPath("$.oneChild").value(20830))
        .andExpect(jsonPath("$.twoChildren").value(45830)).andExpect(jsonPath("$.extraPerChild").value(33330));
    tenant(get(RULES + "/insurance-rates").param("year", "2026"))
        .andExpect(jsonPath("$.content.length()").value(5))
        .andExpect(jsonPath("$.content[?(@.insuranceType == 'NATIONAL_PENSION')].baseMax",
            org.hamcrest.Matchers.contains(6370000, 6590000)));
    tenant(body(post(WITHHOLDING), withholding(3_000_000, 3, 1, 100, "2026-12-25")))
        .andExpect(jsonPath("$.health").value(107850)).andExpect(jsonPath("$.longTermCare").value(14170))
        .andExpect(jsonPath("$.basis.taxTableEffectiveDate").value("2026-03-01"))
        .andExpect(jsonPath("$.basis.childDeduction").value(20830))
        .andExpect(jsonPath("$.basis.pensionBase").value(3000000))
        .andExpect(jsonPath("$.basis.rateStartDates.NATIONAL_PENSION").value("2026-07-01"))
        .andExpect(jsonPath("$.calcDetail.nationalPension").value("3,000,000 × 4.75% = 142,500"));
  }

  @Test
  void estimatesFixedPayAndTaxesFromTenantStructure() throws Exception {
    long structure = structure(SEED_TENANT, "MONTHLY", true, "2026 preview");
    detailItem(structure, "BASE_PAY", null);
    detailItem(structure, "MEAL", 200000L);
    for (String code : List.of("NATIONAL_PENSION", "HEALTH_INSURANCE", "LONG_TERM_CARE",
        "EMPLOYMENT_INSURANCE", "INCOME_TAX", "LOCAL_INCOME_TAX")) detailItem(structure, code, null);
    var form = form(structure, "MONTHLY", 3_000_000);
    form.put("items", List.of(Map.of("elementId", element("POSITION"), "action", "ADD", "amount", 150000)));
    tenant(body(post(PREVIEW), form)).andExpect(status().isOk())
        .andExpect(jsonPath("$.payDate").value("2026-12-25"))
        .andExpect(jsonPath("$.totalPayment").value(3350000))
        .andExpect(jsonPath("$.taxableAmount").value(3150000))
        .andExpect(jsonPath("$.totalDeduction").value(323380))
        .andExpect(jsonPath("$.netPay").value(3026620))
        .andExpect(jsonPath("$.deductions[?(@.name == '소득세')].amount", hasItem(15730)))
        .andExpect(jsonPath("$.deductions[?(@.name == '국민연금')].amount", hasItem(149620)));
    jdbc.update("""
        UPDATE payroll_structure_items SET default_amount = 300000
        WHERE tenant_id = ? AND structure_id = ? AND element_id = ?
        """, SEED_TENANT, structure, element("MEAL"));
    tenant(body(post(PREVIEW), form)).andExpect(jsonPath("$.taxableAmount").value(3250000));
    jdbc.update("DELETE FROM payroll_structure_items WHERE tenant_id = ? AND structure_id = ? AND element_id = ?",
        SEED_TENANT, structure, element("NATIONAL_PENSION"));
    tenant(body(post(PREVIEW), form)).andExpect(jsonPath("$.deductions.length()").value(5))
        .andExpect(jsonPath("$.deductions[?(@.name == '국민연금')]").isEmpty());
    problem(mvc.perform(body(post(PREVIEW), form).header("Authorization",
        DB.token(UUID.randomUUID(), "tenant", CALCULATE))), 400, "VALIDATION_FAILED")
        .andExpect(jsonPath("$.errors[0].code").value("STRUCTURE_NOT_USABLE"));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM payroll_assignments WHERE tenant_id = ?",
        Long.class, SEED_TENANT)).isZero();
  }

  @Test
  void calculatesAnnualAndHourlyAndUsesNextMonthPayDate() throws Exception {
    long annual = structure(SEED_TENANT, "MONTHLY", true, "Annual preview");
    detailItem(annual, "BASE_PAY", null);
    tenant(body(post(PREVIEW), form(annual, "ANNUAL", 40_000_000)))
        .andExpect(jsonPath("$.payments[0].amount").value(3333333));
    long hourly = structure(SEED_TENANT, "HOURLY", false, "Hourly preview");
    detailItem(hourly, "BASE_PAY", null);
    jdbc.update("UPDATE payroll_structures SET pay_day_rule = 'NEXT_MONTH_05' WHERE tenant_id = ? AND id = ?",
        SEED_TENANT, hourly);
    tenant(body(post(PREVIEW), form(hourly, "HOURLY", 12_000)))
        .andExpect(jsonPath("$.payDate").value("2027-01-05"))
        .andExpect(jsonPath("$.payments[0].amount").value(0))
        .andExpect(jsonPath("$.payments[0].calcDetail").value("근태 필요, 0시간 기준"));
    problem(tenant(body(post(PREVIEW), form(hourly, "MONTHLY", 12000))), 400, "VALIDATION_FAILED")
        .andExpect(jsonPath("$.errors[0].code").value("INPUT_MODE_MISMATCH"));
  }

  @Test
  void appliesPercentManualOvertimeAndExclusionInFixedPay() throws Exception {
    long structure = structure(SEED_TENANT, "MONTHLY", false, "Mixed preview");
    detailItem(structure, "BASE_PAY", null);
    detailItem(structure, "MEAL", 200000L);
    detailItem(structure, "OVERTIME", null);
    jdbc.update("""
        INSERT INTO payroll_elements(tenant_id, code, name, kind, category, calc_type, calc_rate)
        VALUES (?, 'PCT_TEST', '요율 수당', 'PAYMENT', 'FIXED', 'PERCENT', 1.1250),
               (?, 'MANUAL_TEST', '직접 수당', 'PAYMENT', 'FIXED', 'MANUAL', NULL)
        """, SEED_TENANT, SEED_TENANT);
    detailItem(structure, "PCT_TEST", null);
    detailItem(structure, "MANUAL_TEST", 5000L);
    jdbc.update("""
        UPDATE payroll_structure_items SET default_rate = 2.33
        WHERE tenant_id = ? AND structure_id = ? AND element_id = ?
        """, SEED_TENANT, structure, element("PCT_TEST"));
    var form = form(structure, "MONTHLY", 3_000_001);
    form.put("items", List.of(Map.of("elementId", element("MEAL"), "action", "EXCLUDE")));
    tenant(body(post(PREVIEW), form)).andExpect(status().isOk())
        .andExpect(jsonPath("$.totalPayment").value(3074901))
        .andExpect(jsonPath("$.totalDeduction").value(0))
        .andExpect(jsonPath("$.payments[?(@.name == '요율 수당')].amount", hasItem(69900)))
        .andExpect(jsonPath("$.payments[?(@.name == '연장근로수당')].amount", hasItem(0)))
        .andExpect(jsonPath("$.payments[?(@.name == '식대')]").isEmpty());
  }

  @Test
  void uploadsAll647RowsAndDoesNotReuseWrongEffectiveFormula() throws Exception {
    byte[] csv = new ClassPathResource("db/tax-tables/2026-03-01.csv").getContentAsByteArray();
    LocalDate future = LocalDate.of(2099, 1, 1);
    try {
      upload(future.toString(), csv).andExpect(status().isCreated())
          .andExpect(jsonPath("$.rows").value(647)).andExpect(jsonPath("$.warnings.length()").value(1));
      assertThat(rules.taxRows(future, null, null)).isEqualTo(rules.taxRows(RuleTestCases.MARCH, null, null));
      problem(upload(future.toString(), csv), 409, "TAX_TABLE_EXISTS");
      problem(tenant(body(post(WITHHOLDING), withholding(12_000_000, 1, 0, 100, "2099-02-25"))),
          400, "RULE_NOT_FOUND").andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("초과 식")));
    } finally {
      jdbc.update("DELETE FROM payroll_tax_table_rows WHERE effective_date = ?", future);
    }
  }

  @Test
  void rejectsInvalidCsvWithLineAndDoesNotInsertPartOfFile() throws Exception {
    String date = "2099-01-02";
    String header = "salary_from,salary_to,family_1,family_2,family_3,family_4,family_5,family_6,family_7,family_8,family_9,family_10,family_11\n";
    String first = "770,775,10,9,8,7,6,5,4,3,2,1,0\n";
    for (String bad : List.of("775,780,1", "775,780,abc,9,8,7,6,5,4,3,2,1,0",
        "777,780,10,9,8,7,6,5,4,3,2,1,0", "775,780,10,11,8,7,6,5,4,3,2,1,0",
        "775,775,10,9,8,7,6,5,4,3,2,1,0")) {
      problem(upload(date, (header + first + bad).getBytes(StandardCharsets.UTF_8)), 400, "INVALID_CSV")
          .andExpect(jsonPath("$.line").value(3)).andExpect(jsonPath("$.reason").isNotEmpty());
    }
    assertThat(rules.taxRows(LocalDate.parse(date), null, null)).isEmpty();
  }

  @Test
  void storesRateBatchByIdAndRejectsPeriodAndKeyConflictsAtomically() throws Exception {
    platform(body(post(BATCH), Map.of("rows", List.of(rate("C", null, "2025-01-01", "2025-03-31")))), MANAGE)
        .andExpect(status().isOk()).andExpect(jsonPath("$.created").value(1));
    long id = jdbc.queryForObject("""
        SELECT id FROM payroll_insurance_rates WHERE insurance_type = 'EMPLOYMENT' AND start_date = DATE '2025-01-01'
        """, Long.class);
    try {
      platform(body(post(BATCH), Map.of("rows", List.of(rate("U", id, "2025-02-01", "2025-06-30")))), MANAGE)
          .andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(1));
      assertThat(jdbc.queryForObject("SELECT start_date FROM payroll_insurance_rates WHERE id = ?",
          LocalDate.class, id)).isEqualTo(LocalDate.of(2025, 2, 1));
      var safe = rate("C", null, "2024-01-01", "2024-12-31");
      var overlap = rate("C", null, "2025-06-30", "2025-08-01");
      problem(platform(body(post(BATCH), Map.of("rows", List.of(safe, overlap))), MANAGE),
          400, "VALIDATION_FAILED").andExpect(jsonPath("$.errors[0].code").value("PERIOD_OVERLAP"));
      assertThat(jdbc.queryForObject("""
          SELECT count(*) FROM payroll_insurance_rates WHERE insurance_type = 'EMPLOYMENT' AND start_date = DATE '2024-01-01'
          """, Long.class)).isZero();
      problem(platform(body(post(BATCH), Map.of("rows", List.of(rate("C", null, "2026-01-01", "2026-03-31")))), MANAGE),
          409, "DUPLICATE_RATE");
      platform(body(post(BATCH), Map.of("rows", List.of(Map.of("rowStatus", "D", "id", id)))), MANAGE)
          .andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(1));
      assertThat(jdbc.queryForObject("SELECT count(*) FROM payroll_insurance_rates WHERE id = ?", Long.class, id)).isZero();
    } finally {
      jdbc.update("DELETE FROM payroll_insurance_rates WHERE id = ?", id);
    }
  }

  @Test
  void authorizesExistingRoleSetsAndSeparatesContexts() throws Exception {
    long structure = structure(SEED_TENANT, "MONTHLY", false, "Permission preview");
    detailItem(structure, "BASE_PAY", null);
    String roles = new ClassPathResource("db/roles-payroll-service.sql").getContentAsString(StandardCharsets.UTF_8);
    var sets = java.util.regex.Pattern.compile("ARRAY\\[([^]]+)\\]").matcher(roles);
    for (int role = 0; role < 2; role++) {
      assertThat(sets.find()).isTrue();
      String token = DB.token(SEED_TENANT, "tenant", sets.group(1).replace("'", "").split(","));
      for (String path : List.of("/tax-tables", "/tax-tables/versions", "/child-deductions", "/insurance-rates")) {
        mvc.perform(get(RULES + path).header("Authorization", token)).andExpect(status().isOk());
      }
      mvc.perform(body(post(WITHHOLDING), withholding(3_000_000, 3, 1, 100, "2026-12-25"))
          .header("Authorization", token)).andExpect(status().isOk());
      mvc.perform(body(post(PREVIEW), form(structure, "MONTHLY", 3000000))
          .header("Authorization", token)).andExpect(status().isOk());
    }
    for (String path : List.of("/tax-tables", "/tax-tables/versions", "/child-deductions", "/insurance-rates")) {
      platform(get(RULES + path), READ).andExpect(status().isOk());
    }
    platform(body(post(WITHHOLDING), withholding(3_000_000, 3, 1, 100, "2026-12-25")), CALCULATE)
        .andExpect(status().isOk()).andExpect(jsonPath("$.incomeTax").isNumber());
    problem(platform(get(RULES + "/tax-tables"), MANAGE), 403, "ACCESS_DENIED");
    problem(platform(body(post(WITHHOLDING), withholding(3_000_000, 3, 1, 100, "2026-12-25")), READ),
        403, "ACCESS_DENIED");
    problem(platform(body(post(PREVIEW), form(structure, "MONTHLY", 3000000)), CALCULATE), 403, "ACCESS_DENIED");
    problem(platform(body(post(BATCH), Map.of("rows", List.of())), READ), 403, "ACCESS_DENIED");
    problem(tenant(body(post(BATCH), Map.of("rows", List.of()))), 403, "ACCESS_DENIED");
    var csv = new MockMultipartFile("file", "rates.csv", "text/csv", new byte[0]);
    var forbiddenUpload = multipart(UPLOAD).file(csv).param("effectiveDate", "2099-01-01")
        .header("Authorization", DB.token(SEED_TENANT, "tenant", MANAGE));
    problem(mvc.perform(forbiddenUpload), 403, "ACCESS_DENIED");
  }

  private Map<String, Object> withholding(long amount, int family, int children, int ratio, String payDate) {
    return Map.of("taxableAmount", amount, "taxFamilyCount", family, "taxChildCount", children,
        "withholdingRate", ratio, "payDate", payDate);
  }

  private Map<String, Object> form(long structure, String mode, long amount) {
    return new LinkedHashMap<>(Map.of("structureId", structure, "inputMode", mode, "baseAmount", amount,
        "startDate", "2026-12-01", "payMonth", "2026-12", "taxFamilyCount", 3,
        "taxChildCount", 1, "withholdingRate", 100, "items", List.of()));
  }

  private Map<String, Object> rate(String action, Long id, String start, String end) {
    var form = new LinkedHashMap<String, Object>(Map.of("rowStatus", action, "insuranceType", "EMPLOYMENT",
        "startDate", start, "endDate", end, "employeeRate", "0.9", "employerRate", "0.9"));
    if (id != null) form.put("id", id);
    return form;
  }

  private long structure(UUID tenant, String payType, boolean annual, String name) {
    return jdbc.queryForObject("""
        INSERT INTO payroll_structures(tenant_id, name, pay_type, annual_input_yn, pay_day_rule)
        VALUES (?, ?, ?, ?, 'THIS_MONTH_25') RETURNING id
        """, Long.class, tenant, name, payType, annual ? "Y" : "N");
  }

  private long element(String code) {
    return jdbc.queryForObject("SELECT id FROM payroll_elements WHERE tenant_id = ? AND code = ?",
        Long.class, SEED_TENANT, code);
  }

  private void detailItem(long structure, String code, Long amount) {
    jdbc.update("""
        INSERT INTO payroll_structure_items(tenant_id, structure_id, element_id, default_amount)
        VALUES (?, ?, ?, ?)
        """, SEED_TENANT, structure, element(code), amount);
  }

  private ResultActions upload(String date, byte[] csv) throws Exception {
    return platform(multipart(UPLOAD).file(new MockMultipartFile("file", "tax-table.csv", "text/csv", csv))
        .param("effectiveDate", date), MANAGE);
  }

  private ResultActions tenant(MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(request.header("Authorization", DB.token(SEED_TENANT, "tenant", READ, CALCULATE)));
  }

  private ResultActions platform(AbstractMockHttpServletRequestBuilder<?> request, String permission) throws Exception {
    return mvc.perform(request.header("Authorization", DB.token(null, "platform", permission)));
  }

  private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Object payload) {
    return request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(payload));
  }

  private ResultActions problem(ResultActions result, int step, String code) throws Exception {
    return result.andExpect(status().is(step)).andExpect(jsonPath("$.code").value(code));
  }
}

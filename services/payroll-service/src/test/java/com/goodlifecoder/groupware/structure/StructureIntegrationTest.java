package com.goodlifecoder.groupware.structure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.goodlifecoder.groupware.support.PayrollPostgresTestSupport;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

/** GP-39의 HTTP 계약과 원자적 저장을 실제 PostgreSQL 스키마, ES256 인증 필터로 검증한다. */
@SpringBootTest(
    properties = {
      "spring.config.location=classpath:/application.yaml",
      "spring.cloud.config.enabled=false",
      "spring.cloud.bus.enabled=false",
      "eureka.client.enabled=false",
      "spring.cloud.compatibility-verifier.enabled=false"
    })
class StructureIntegrationTest {
  private static final PayrollPostgresTestSupport POSTGRES = new PayrollPostgresTestSupport("gp39");
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String PATH = "/payroll/structures";
  private static final String READ = "payroll:getStructures";
  private static final String WRITE = "payroll:saveStructures";

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbc;
  private MockMvc mvc;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) throws Exception {
    POSTGRES.configure(properties);
  }

  @AfterAll
  static void clean() throws Exception {
    POSTGRES.clean();
  }

  @BeforeEach
  void setup() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void listOrdersByNameFiltersUseAndCountsOnlyCurrentAssignments() throws Exception {
    UUID tenant = UUID.randomUUID();
    long active = create(tenant, form("Z active"));
    var inactive = form("A inactive");
    inactive.put("use", false);
    long inactiveId = create(tenant, inactive);
    assignment(tenant, active, 1, false);
    assignment(tenant, active, 2, false);
    assignment(tenant, active, 3, true);
    assignment(tenant, inactiveId, 4, true);

    mvc.perform(get(PATH).header("Authorization", approver(tenant)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[0].name").value("A inactive"))
        .andExpect(jsonPath("$.content[0].headcount").value(0))
        .andExpect(jsonPath("$.content[0].use").value(false))
        .andExpect(jsonPath("$.content[1].name").value("Z active"))
        .andExpect(jsonPath("$.content[1].headcount").value(2))
        .andExpect(jsonPath("$.content[1].payType").value("MONTHLY"))
        .andExpect(jsonPath("$.content[1].annualInput").value(false))
        .andExpect(jsonPath("$.content[1].version").value(0));
    for (boolean use : List.of(true, false)) {
      mvc.perform(get(PATH).param("use", String.valueOf(use)).header("Authorization", approver(tenant)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.content.length()").value(1))
          .andExpect(jsonPath("$.content[0].use").value(use));
    }
    mvc.perform(get(PATH).param("use", "unknown").header("Authorization", approver(tenant)))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
  }

  @Test
  void detailOrdersItemsAndChecksDraftRunsForTenantAndStructure() throws Exception {
    UUID tenant = UUID.randomUUID();
    long basePay = element(tenant, "BASE_PAY", "PAYMENT", true);
    long meal = element(tenant, "MEAL", "PAYMENT", true);
    long position = element(tenant, "POSITION", "PAYMENT", true);
    long pension = element(tenant, "NATIONAL_PENSION", "DEDUCTION", true);
    long structure = create(tenant, form("Structure", Map.of("elementId", pension, "sortOrder", -5),
        Map.of("elementId", meal, "sortOrder", 5), Map.of("elementId", position),
        Map.of("elementId", basePay, "sortOrder", 5)));
    run(UUID.randomUUID(), null, "TARGET", YearMonth.of(2026, 12));
    run(tenant, create(tenant, form("Other")), "ATTENDANCE", YearMonth.of(2026, 10));
    long runId = run(tenant, structure, "CONFIRMED", YearMonth.of(2026, 11));
    disableElement(tenant, basePay);

    detail(tenant, structure).andExpect(status().isOk())
        .andExpect(jsonPath("$.draftRunExists").value(false))
        .andExpect(jsonPath("$.items[*].elementCode",
            contains("POSITION", "BASE_PAY", "MEAL", "NATIONAL_PENSION")))
        .andExpect(jsonPath("$.items[1].elementName").value("BASE_PAY"))
        .andExpect(jsonPath("$.items[1].elementUse").value(false))
        .andExpect(jsonPath("$.items[2].elementUse").value(true))
        .andExpect(jsonPath("$.items[3].kind").value("DEDUCTION"));
    for (String draftStatus : List.of("TARGET", "ATTENDANCE", "REVIEW")) {
      jdbc.update("UPDATE payroll_runs SET status = ? WHERE tenant_id = ? AND id = ?",
          draftStatus, tenant, runId);
      detail(tenant, structure).andExpect(jsonPath("$.draftRunExists").value(true));
    }
    jdbc.update("UPDATE payroll_runs SET status = 'SENT' WHERE tenant_id = ? AND id = ?", tenant, runId);
    detail(tenant, structure).andExpect(jsonPath("$.draftRunExists").value(false));
    run(tenant, null, "TARGET", YearMonth.of(2026, 12));
    detail(tenant, structure).andExpect(jsonPath("$.draftRunExists").value(true));
  }

  @Test
  void permissionsAndContextsApplyToAllSixEndpoints() throws Exception {
    UUID tenant = UUID.randomUUID();
    long id = create(tenant, form("Source"));
    for (var request : requests(id)) {
      mvc.perform(request).andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }
    for (String contextName : List.of("account", "platform")) {
      for (var request : requests(id)) {
        mvc.perform(request.header("Authorization", POSTGRES.token(null, contextName, READ, WRITE)))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
      }
    }
    String drafter = POSTGRES.token(tenant, "tenant", READ);
    var readRequests = requests(id);
    for (var request : readRequests.subList(0, 2)) {
      mvc.perform(request.header("Authorization", drafter)).andExpect(status().isOk());
    }
    for (var request : readRequests.subList(2, 6)) {
      mvc.perform(request.header("Authorization", drafter)).andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }
    String approver = approver(tenant);
    int[] expected = {200, 200, 201, 200, 201, 204};
    var approvedRequests = requests(id);
    for (int index = 0; index < expected.length; index++) {
      mvc.perform(approvedRequests.get(index).header("Authorization", approver))
          .andExpect(status().is(expected[index]));
    }
  }

  @Test
  void tenantIsolationAndIgnoredClientFields() throws Exception {
    UUID a = UUID.randomUUID();
    UUID b = UUID.randomUUID();
    long bElement = element(b, "PRIVATE", "PAYMENT", true);
    long bStructure = create(b, form("Shared name", Map.of("elementId", bElement)));
    var forged = form("Shared name");
    forged.put("id", bStructure);
    forged.put("tenant_id", b);
    forged.put("headcount", 20);
    forged.put("draftRunExists", true);
    forged.put("version", 40);
    long aStructure = create(a, forged);
    assertThat(aStructure).isNotEqualTo(bStructure);
    mvc.perform(get(PATH).param("tenant_id", b.toString()).header("Authorization", approver(a)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(aStructure))
        .andExpect(jsonPath("$.content.length()").value(1));
    detail(a, aStructure).andExpect(jsonPath("$.draftRunExists").value(false))
        .andExpect(jsonPath("$.version").value(0));

    for (var request : List.of(get(PATH + "/{id}", bStructure),
        body(put(PATH + "/{id}", bStructure), version(forged, 0)),
        body(post(PATH + "/{id}/copy", bStructure), Map.of("name", "Forged copy", "tenant_id", b)),
        delete(PATH + "/{id}", bStructure).param("version", "0"))) {
      mvc.perform(request.header("Authorization", approver(a)))
          .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }
    var badItems = form("Cross tenant", Map.of("elementId", bElement));
    invalid(send(a, post(PATH), badItems), "items[0].elementId", "ELEMENT_NOT_USABLE");
    invalid(send(a, put(PATH + "/{id}", aStructure), version(badItems, 0)),
        "items[0].elementId", "ELEMENT_NOT_USABLE");
    detail(b, bStructure).andExpect(jsonPath("$.name").value("Shared name"))
        .andExpect(jsonPath("$.items.length()").value(1));
  }

  @Test
  void creationAppliesDefaultsAndValidatesRequiredAndInvalidFields() throws Exception {
    UUID tenant = UUID.randomUUID();
    long element = element(tenant, "BASE_PAY", "PAYMENT", true);
    long inactive = element(tenant, "INACTIVE", "PAYMENT", false);
    send(tenant, post(PATH), form("Defaults", Map.of("elementId", element)))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.annualInput").value(false))
        .andExpect(jsonPath("$.periodStartDay").value(1)).andExpect(jsonPath("$.attendanceMode").value("MANUAL"))
        .andExpect(jsonPath("$.use").value(true)).andExpect(jsonPath("$.version").value(0))
        .andExpect(jsonPath("$.items[0].required").value(false)).andExpect(jsonPath("$.items[0].sortOrder").value(0));
    var required = send(tenant, post(PATH), Map.of("items", List.of(Map.of())));
    for (String field : List.of("name", "payType", "payDayRule", "items[0].elementId")) {
      invalid(required, field, "REQUIRED");
    }
    var bad = form("x".repeat(101), Map.of("elementId", element, "defaultAmount", -1, "defaultRate", -2),
        Map.of("elementId", element));
    bad.putAll(Map.of("payType", "HOURLY", "annualInput", true, "attendanceMode", "UNKNOWN",
        "payDayRule", "NEXT_MONTH_29", "periodStartDay", 29, "remark", "x".repeat(501),
        "payslipFooter", "x".repeat(501)));
    var invalidValues = send(tenant, post(PATH), bad);
    for (String field : List.of("name", "annualInput", "attendanceMode", "payDayRule", "periodStartDay",
        "items[0].defaultAmount", "items[0].defaultRate", "remark", "payslipFooter")) {
      invalid(invalidValues, field, "INVALID_VALUE");
    }
    invalid(invalidValues, "items[1].elementId", "DUPLICATE_ELEMENT");
    bad = form("Invalid pay type");
    bad.put("payType", "UNKNOWN");
    invalid(send(tenant, post(PATH), bad), "payType", "INVALID_VALUE");
    for (String payDay : List.of("THIS_MONTH_00", "THIS_MONTH_1", "LAST_MONTH_15", "NEXT_MONTH_29")) {
      bad = form("Invalid pay day");
      bad.put("payDayRule", payDay);
      invalid(send(tenant, post(PATH), bad), "payDayRule", "INVALID_VALUE");
    }
    invalid(send(tenant, post(PATH), form("Inactive", Map.of("elementId", inactive))),
        "items[0].elementId", "ELEMENT_NOT_USABLE");
    invalid(send(tenant, post(PATH), form("Missing item", Map.of("elementId", Long.MAX_VALUE))),
        "items[0].elementId", "ELEMENT_NOT_USABLE");
    assertThat(jdbc.queryForObject(
        "SELECT count(*) FROM payroll_structures WHERE tenant_id = ?", Long.class, tenant)).isEqualTo(1);
  }

  @Test
  void updatePreservesItemIdAndRollsBackWhenAnyItemFails() throws Exception {
    UUID tenant = UUID.randomUUID();
    long retained = element(tenant, "KEEP", "PAYMENT", true);
    long removed = element(tenant, "REMOVE", "PAYMENT", true);
    long added = element(tenant, "ADD", "DEDUCTION", true);
    long id = create(tenant, form("Before", Map.of("elementId", retained), Map.of("elementId", removed)));
    long retainedId = itemId(tenant, id, retained);
    disableElement(tenant, retained);
    var edited = form("After",
        Map.of("elementId", retained, "defaultAmount", 150000, "required", true, "sortOrder", 5),
        Map.of("elementId", added, "defaultRate", 4.75));
    invalid(send(tenant, put(PATH + "/{id}", id), edited), "version", "REQUIRED");
    send(tenant, put(PATH + "/{id}", id), version(edited, 0))
        .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].id").value(retainedId))
        .andExpect(jsonPath("$.items[0].elementUse").value(false))
        .andExpect(jsonPath("$.items[0].defaultAmount").value(150000))
        .andExpect(jsonPath("$.items[0].required").value(true))
        .andExpect(jsonPath("$.items[1].defaultRate").value(4.75));
    assertThat(jdbc.queryForObject("""
        SELECT count(*) FROM payroll_structure_items WHERE tenant_id = ? AND structure_id = ? AND element_id = ?
        """, Long.class, tenant, id, removed)).isZero();

    var bad = version(form("Must roll back", Map.of("elementId", added, "defaultRate", 6),
        Map.of("elementId", Long.MAX_VALUE)), 1);
    invalid(send(tenant, put(PATH + "/{id}", id), bad), "items[1].elementId", "ELEMENT_NOT_USABLE");
    detail(tenant, id).andExpect(jsonPath("$.name").value("After"))
        .andExpect(jsonPath("$.version").value(1))
        .andExpect(jsonPath("$.items[0].id").value(retainedId))
        .andExpect(jsonPath("$.items[1].defaultRate").value(4.75));
    conflict(send(tenant, put(PATH + "/{id}", id), version(edited, 0)), "VERSION_CONFLICT");
  }

  @Test
  void requiresItemsAndClearsExistingItemsOnlyWithAnExplicitEmptyList() throws Exception {
    UUID tenant = UUID.randomUUID();
    long element = element(tenant, "BASE_PAY", "PAYMENT", true);
    long id = create(tenant, form("Before", Map.of("elementId", element)));
    long originalItem = itemId(tenant, id, element);
    var request = form("After");
    request.remove("items");
    for (boolean explicitNull : List.of(false, true)) {
      if (explicitNull) request.put("items", null);
      invalid(send(tenant, post(PATH), request), "items", "REQUIRED");
      invalid(send(tenant, put(PATH + "/{id}", id), version(request, 0)), "items", "REQUIRED");
      detail(tenant, id).andExpect(jsonPath("$.name").value("Before"))
          .andExpect(jsonPath("$.version").value(0))
          .andExpect(jsonPath("$.items.length()").value(1))
          .andExpect(jsonPath("$.items[0].id").value(originalItem));
    }
    request.put("items", List.of());
    send(tenant, post(PATH), form("Empty")).andExpect(status().isCreated())
        .andExpect(jsonPath("$.items").isEmpty());
    send(tenant, put(PATH + "/{id}", id), version(request, 0)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.version").value(1));
    detail(tenant, id).andExpect(jsonPath("$.items").isEmpty());
  }

  @Test
  void duplicateNameChecksOnlySameTenantAndAllowsUpdatingSelf() throws Exception {
    UUID tenant = UUID.randomUUID();
    long id = create(tenant, form("Same"));
    create(tenant, form("Other"));
    conflict(send(tenant, post(PATH), form("Same")), "DUPLICATE_NAME");
    conflict(send(tenant, put(PATH + "/{id}", id), version(form("Other"), 0)), "DUPLICATE_NAME");
    send(tenant, put(PATH + "/{id}", id), version(form("Same"), 0))
        .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
  }

  @Test
  void concurrentUpdatesWithSameVersionAllowOnlyOneWrite() throws Exception {
    UUID tenant = UUID.randomUUID();
    long id = create(tenant, form("Before"));
    try (var pool = Executors.newFixedThreadPool(2)) {
      var tasks = List.<Callable<ResultActions>>of(
          () -> send(tenant, put(PATH + "/{id}", id), version(form("First"), 0)),
          () -> send(tenant, put(PATH + "/{id}", id), version(form("Second"), 0)));
      var responses = pool.invokeAll(tasks);
      var first = responses.get(0).get();
      var second = responses.get(1).get();
      assertThat(List.of(first.andReturn().getResponse().getStatus(), second.andReturn().getResponse().getStatus()))
          .containsExactlyInAnyOrder(200, 409);
      boolean firstWon = first.andReturn().getResponse().getStatus() == 200;
      conflict(firstWon ? second : first, "VERSION_CONFLICT");
      detail(tenant, id).andExpect(jsonPath("$.name").value(firstWon ? "First" : "Second"))
          .andExpect(jsonPath("$.version").value(1));
    }
  }

  @Test
  void copyClonesSettingsAndItemsIncludingInactiveElements() throws Exception {
    UUID tenant = UUID.randomUUID();
    long meal = element(tenant, "MEAL", "PAYMENT", true);
    long pension = element(tenant, "NATIONAL_PENSION", "DEDUCTION", true);
    var original = form("Original",
        Map.of("elementId", meal, "defaultAmount", 100000, "required", true, "sortOrder", 2),
        Map.of("elementId", pension, "defaultRate", 4.75, "sortOrder", 1));
    original.putAll(Map.of("annualInput", true, "periodStartDay", 28, "attendanceMode", "LINKED",
        "payDayRule", "NEXT_MONTH_05", "payslipFooter", "Footer", "remark", "Remark", "use", false));
    long id = create(tenant, original);
    send(tenant, put(PATH + "/{id}", id), version(original, 0)).andExpect(status().isOk());
    disableElement(tenant, meal);
    var copied = send(tenant, post(PATH + "/{id}/copy", id), Map.of("name", "Copy"))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.name").value("Copy"))
        .andExpect(jsonPath("$.use").value(true)).andExpect(jsonPath("$.version").value(0));
    long copyId = responseId(copied);
    assertThat(copyId).isNotEqualTo(id);
    assertThat(itemId(tenant, copyId, meal)).isNotEqualTo(itemId(tenant, id, meal));
    for (String field : List.of("payType", "annualInput", "periodStartDay", "attendanceMode", "payDayRule",
        "payslipFooter", "remark")) {
      copied.andExpect(jsonPath("$." + field).value(original.get(field)));
    }
    copied.andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].elementUse").value(false))
        .andExpect(jsonPath("$.items[0].defaultAmount").value(100000))
        .andExpect(jsonPath("$.items[0].required").value(true))
        .andExpect(jsonPath("$.items[0].sortOrder").value(2))
        .andExpect(jsonPath("$.items[1].defaultRate").value(4.75));
    conflict(send(tenant, post(PATH + "/{id}/copy", id), Map.of("name", "Copy")), "DUPLICATE_NAME");
    invalid(send(tenant, post(PATH + "/{id}/copy", id), Map.of()), "name", "REQUIRED");
    invalid(send(tenant, post(PATH + "/{id}/copy", id), Map.of("name", "x".repeat(101))),
        "name", "INVALID_VALUE");
  }

  @Test
  void deleteRequiresVersionAndBlocksAssignmentHistoryAndRunReferences() throws Exception {
    UUID tenant = UUID.randomUUID();
    long element = element(tenant, "BASE_PAY", "PAYMENT", true);
    long active = create(tenant, form("Current assignment", Map.of("elementId", element)));
    assignment(tenant, active, 1, false);
    long ended = create(tenant, form("Historical assignment", Map.of("elementId", element)));
    assignment(tenant, ended, 2, true);
    long run = create(tenant, form("Confirmed run", Map.of("elementId", element)));
    run(tenant, run, "CONFIRMED", YearMonth.of(2026, 12));
    for (long id : List.of(active, ended, run)) {
      conflict(remove(tenant, id, 0), "STRUCTURE_IN_USE");
      detail(tenant, id).andExpect(jsonPath("$.use").value(true))
          .andExpect(jsonPath("$.items.length()").value(1));
    }
    long free = create(tenant, form("Unused", Map.of("elementId", element)));
    invalid(mvc.perform(delete(PATH + "/{id}", free).header("Authorization", approver(tenant))),
        "version", "REQUIRED");
    conflict(remove(tenant, free, 1), "VERSION_CONFLICT");
    detail(tenant, free).andExpect(jsonPath("$.items.length()").value(1));
    remove(tenant, free, 0).andExpect(status().isNoContent()).andExpect(content().string(""));
    detail(tenant, free).andExpect(status().isNotFound());
    assertThat(jdbc.queryForObject("""
        SELECT count(*) FROM payroll_structure_items WHERE tenant_id = ? AND structure_id = ?
        """, Long.class, tenant, free)).isZero();
  }

  @Test
  void databaseForeignKeyFailureReturnsConflictAndRestoresItems() throws Exception {
    UUID tenant = UUID.randomUUID();
    long element = element(tenant, "BASE_PAY", "PAYMENT", true);
    long id = create(tenant, form("Referenced", Map.of("elementId", element)));
    // 사전 조회에 없는 FK를 임시 테스트 스키마에 만들어 DB가 삭제를 거절하는 경로를 재현한다.
    jdbc.execute("""
        CREATE TABLE gp39_reference (
          tenant_id UUID NOT NULL, structure_id BIGINT NOT NULL,
          FOREIGN KEY (tenant_id, structure_id) REFERENCES payroll_structures(tenant_id, id))
        """);
    try {
      jdbc.update("INSERT INTO gp39_reference(tenant_id, structure_id) VALUES (?, ?)", tenant, id);
      conflict(remove(tenant, id, 0), "STRUCTURE_IN_USE");
      detail(tenant, id).andExpect(jsonPath("$.items.length()").value(1));
    } finally {
      jdbc.execute("DROP TABLE gp39_reference");
    }
  }

  @Test
  void elementBatchStillBlocksDeletionOfAReferencedElement() throws Exception {
    UUID tenant = UUID.randomUUID();
    long element = element(tenant, "CUSTOM", "PAYMENT", true);
    create(tenant, form("References element", Map.of("elementId", element)));
    var deleteRow = Map.of("rowStatus", "D", "id", element, "version", 0);
    conflict(mvc.perform(body(post("/payroll/elements/batch"), Map.of("rows", List.of(deleteRow)))
        .header("Authorization", POSTGRES.token(tenant, "tenant", "payroll:saveElements"))),
        "ELEMENT_IN_USE");
  }

  /** 팀 권한 세트에서 이 화면의 승인 권한만 뽑아 요청에 넣는다. */
  private String approver(UUID tenant) throws Exception {
    return POSTGRES.token(tenant, "tenant", READ, WRITE);
  }

  /** 상태·응답 본문 검증이 필요한 요청에 한국어를 그대로 포함하는 JSON을 설정한다. */
  private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Object payload) {
    return request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(payload));
  }

  private ResultActions send(UUID tenant, MockHttpServletRequestBuilder request, Object payload) throws Exception {
    return mvc.perform(body(request, payload).header("Authorization", approver(tenant)));
  }

  private ResultActions detail(UUID tenant, long id) throws Exception {
    return mvc.perform(get(PATH + "/{id}", id).header("Authorization", approver(tenant)));
  }

  private ResultActions remove(UUID tenant, long id, int version) throws Exception {
    return mvc.perform(delete(PATH + "/{id}", id).param("version", String.valueOf(version))
        .header("Authorization", approver(tenant)));
  }

  private long create(UUID tenant, Map<String, Object> payload) throws Exception {
    return responseId(send(tenant, post(PATH), payload).andExpect(status().isCreated()));
  }

  private long responseId(ResultActions result) throws Exception {
    Number value = JsonPath.read(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id");
    return value.longValue();
  }

  private List<MockHttpServletRequestBuilder> requests(long id) {
    return List.of(get(PATH), get(PATH + "/{id}", id), body(post(PATH), form("Create")),
        body(put(PATH + "/{id}", id), version(form("Edit"), 0)),
        body(post(PATH + "/{id}/copy", id), Map.of("name", "Copy")),
        delete(PATH + "/{id}", id).param("version", "1"));
  }

  private Map<String, Object> form(String name, Map<?, ?>... items) {
    return new LinkedHashMap<>(Map.of("name", name, "payType", "MONTHLY",
        "payDayRule", "THIS_MONTH_25", "items", List.of(items)));
  }

  private Map<String, Object> version(Map<String, Object> form, int version) {
    var request = new LinkedHashMap<>(form);
    request.put("version", version);
    return request;
  }

  private void invalid(ResultActions result, String field, String code) throws Exception {
    result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[?(@.field == '%s')].code", field).value(hasItem(code)));
  }

  private void conflict(ResultActions result, String code) throws Exception {
    result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(code));
  }

  /** 항목 API 호출과 분리해 테넌트별 테스트 항목을 필요한 상태로 준비한다. */
  private long element(UUID tenant, String code, String kind, boolean usable) {
    return jdbc.queryForObject("""
        INSERT INTO payroll_elements(tenant_id, code, name, kind, category, calc_type, use_yn)
        VALUES (?, ?, ?, ?, ?, 'FIXED', ?) RETURNING id
        """, Long.class, tenant, code, code, kind, kind.equals("PAYMENT") ? "FIXED" : "OTHER", usable ? "Y" : "N");
  }

  private void disableElement(UUID tenant, long element) {
    jdbc.update("UPDATE payroll_elements SET use_yn = 'N' WHERE tenant_id = ? AND id = ?", tenant, element);
  }

  private long itemId(UUID tenant, long structure, long element) {
    return jdbc.queryForObject("""
        SELECT id FROM payroll_structure_items WHERE tenant_id = ? AND structure_id = ? AND element_id = ?
        """, Long.class, tenant, structure, element);
  }

  private void assignment(UUID tenant, long structure, long employee, boolean ended) {
    jdbc.update("""
        INSERT INTO payroll_assignments(tenant_id, employee_id, structure_id, input_mode, base_amount,
                                        start_date, end_date)
        VALUES (?, ?, ?, 'MONTHLY', 1000000, DATE '2026-11-01',
                CASE WHEN ? THEN DATE '2026-11-30' ELSE NULL END)
        """, tenant, employee, structure, ended);
  }

  private long run(UUID tenant, Long structure, String state, YearMonth month) {
    return jdbc.queryForObject("""
        INSERT INTO payroll_runs(tenant_id, name, pay_month, pay_date, period_from, period_to, structure_id, status)
        VALUES (?, 'Run', ?, ?, ?, ?, ?, ?)
        RETURNING id
        """, Long.class, tenant, month.toString(), month.atDay(25), month.atDay(1),
        month.atEndOfMonth(), structure, state);
  }
}

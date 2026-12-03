package com.goodlifecoder.groupware.element;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.*;
import java.net.*;
import java.net.http.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 실제 PostgreSQL 임시 스키마+변경하지 않은02 SQL. 생성한 회사/스키마만 테스트 종료 시 제거한다. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.config.location=classpath:/application.yaml",
      "spring.cloud.config.enabled=false",
      "spring.cloud.bus.enabled=false",
      "eureka.client.enabled=false",
      "spring.cloud.compatibility-verifier.enabled=false"
    })
class ElementIntegrationTest {
  static final ECKey KEY;
  static final String SCHEMA = "gp35_" + UUID.randomUUID().toString().replace("-", "");
  static final String URL =
      System.getenv()
          .getOrDefault("PAYROLL_TEST_URL", "jdbc:postgresql://localhost:5432/payroll_service");
  static final String USER = System.getenv().getOrDefault("PAYROLL_TEST_USER", "payroll_service");
  static final String PASSWORD = System.getenv("PAYROLL_TEST_PASSWORD");

  static {
    try {
      KEY = new ECKeyGenerator(Curve.P_256).keyID("es256-2026").generate();
    } catch (Exception e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry p) throws Exception {
    try (var c = DriverManager.getConnection(URL, USER, PASSWORD);
        var statement = c.createStatement()) {
      statement.execute("CREATE SCHEMA " + SCHEMA);
      statement.execute("SET search_path TO " + SCHEMA);
      ScriptUtils.executeSqlScript(c, new ClassPathResource("db/02-schema.sql"));
    }
    p.add("spring.datasource.url", () -> URL + "?currentSchema=" + SCHEMA);
    p.add("spring.datasource.username", () -> USER);
    p.add("spring.datasource.password", () -> PASSWORD);
    String pem =
        "-----BEGIN PUBLIC KEY-----\n"
            + Base64.getEncoder().encodeToString(KEY.toPublicJWK().toECPublicKey().getEncoded())
            + "\n-----END PUBLIC KEY-----";
    p.add("auth.access-token-public", () -> pem);
  }

  @AfterAll
  static void clean() throws Exception {
    try (var c = DriverManager.getConnection(URL, USER, PASSWORD);
        var s = c.createStatement()) {
      s.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }
  }

  @Autowired WebApplicationContext context;
  @Autowired JdbcTemplate jdbc;

  @Value("${local.server.port}")
  int port;

  MockMvc mvc;

  @BeforeEach
  void setup() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  String token(UUID tenant, String context, String... permissions) throws Exception {
    var claims =
        new JWTClaimsSet.Builder()
            .issuer("user-service")
            .subject("test-member")
            .claim("context", context)
            .claim("permissions", List.of(permissions))
            .expirationTime(java.util.Date.from(Instant.now().plusSeconds(300)));
    if (tenant != null) claims.claim("tenant_id", tenant.toString());
    var signed =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.ES256).keyID("es256-2026").build(), claims.build());
    signed.sign(new ECDSASigner(KEY));
    return "Bearer " + signed.serialize();
  }

  List<Map<String, Object>> list(UUID t) throws Exception {
    return JsonPath.read(
        mvc.perform(
                get("/payroll/elements")
                    .header("Authorization", token(t, "tenant", "payroll:getElements")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(),
        "$.content");
  }

  String create(String code) {
    return "{\"rowStatus\":\"C\",\"code\":\""
        + code
        + "\",\"name\":\"사용자"
        + " 항목\",\"kind\":\"PAYMENT\",\"category\":\"FIXED\",\"calcType\":\"FIXED\"}";
  }

  ResultActions batch(UUID t, String rows) throws Exception {
    return mvc.perform(
        post("/payroll/elements/batch")
            .header("Authorization", token(t, "tenant", "payroll:saveElements"))
            .contentType("application/json")
            .content("{\"rows\":[" + rows + "]}"));
  }

  @Test
  void defaultsConcurrentAndRealHttp() throws Exception {
    var tenant = UUID.randomUUID();
    var pool = Executors.newFixedThreadPool(2);
    try {
      var tasks = List.<Callable<Integer>>of(() -> list(tenant).size(), () -> list(tenant).size());
      for (var f : pool.invokeAll(tasks)) assertThat(f.get()).isEqualTo(12);
    } finally {
      pool.shutdownNow();
    }
    assertThat(list(tenant)).allMatch(row -> Boolean.TRUE.equals(row.get("system")));
    var response =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/payroll/elements"))
                    .header("Authorization", token(tenant, "tenant", "payroll:getElements"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat((List<?>) JsonPath.read(response.body(), "$.content")).hasSize(12);
  }

  @Test
  void permissionsContextsAndUnknownPaths() throws Exception {
    var t = UUID.randomUUID();
    mvc.perform(get("/payroll/elements")).andExpect(status().isUnauthorized());
    for (String scope : List.of("account", "platform"))
      mvc.perform(get("/payroll/elements").header("Authorization", token(null, scope, "payroll:*")))
          .andExpect(status().isForbidden());
    mvc.perform(
            get("/payroll/elements").header("Authorization", token(null, "tenant", "payroll:*")))
        .andExpect(status().isForbidden());
    for (String permission : List.of("hr:*", "payroll:getStructures"))
      mvc.perform(get("/payroll/elements").header("Authorization", token(t, "tenant", permission)))
          .andExpect(status().isForbidden());
    mvc.perform(get("/payroll/elements").header("Authorization", token(t, "tenant", "payroll:*")))
        .andExpect(status().isOk());
    mvc.perform(
            post("/payroll/elements/batch")
                .header("Authorization", token(t, "tenant", "payroll:getElements"))
                .contentType("application/json")
                .content("{\"rows\":[]}"))
        .andExpect(status().isForbidden());
    mvc.perform(get("/admin/elements").header("Authorization", token(t, "tenant", "payroll:*")))
        .andExpect(status().isNotFound());
  }

  @Test
  void isolationValidationConflictsAndRollback() throws Exception {
    var a = UUID.randomUUID();
    var b = UUID.randomUUID();
    list(a);
    list(b);
    batch(b, create("PRIVATE_B")).andExpect(status().isOk());
    assertThat(list(a)).noneMatch(r -> "PRIVATE_B".equals(r.get("code")));
    long id =
        jdbc.queryForObject(
            "SELECT id FROM payroll_elements WHERE tenant_id=? AND code='PRIVATE_B'",
            Long.class,
            b);
    for (String operation : List.of("U", "D"))
      batch(
              a,
              "{\"rowStatus\":\""
                  + operation
                  + "\",\"id\":"
                  + id
                  + ",\"version\":0"
                  + (operation.equals("U")
                      ? ",\"code\":\"PRIVATE_B\",\"name\":\"name\",\"kind\":\"PAYMENT\",\"category\":\"FIXED\",\"calcType\":\"FIXED\""
                      : "")
                  + "}")
          .andExpect(status().isNotFound());
    batch(a, create("SAME") + "," + create("SAME"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE_CODE"));
    batch(a, create("NEW")).andExpect(status().isOk());
    batch(a, create("NEW")).andExpect(status().isConflict());
    batch(a, create("ROLLBACK") + "," + create("NEW")).andExpect(status().isConflict());
    assertThat(list(a)).noneMatch(r -> "ROLLBACK".equals(r.get("code")));
    batch(a, "{\"rowStatus\":\"C\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].rowIndex").value(0))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    long system =
        jdbc.queryForObject(
            "SELECT id FROM payroll_elements WHERE tenant_id=? AND code='BASE_PAY'", Long.class, a);
    batch(a, "{\"rowStatus\":\"D\",\"id\":" + system + ",\"version\":0}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SYSTEM_ELEMENT_LOCKED"));
    long custom =
        jdbc.queryForObject(
            "SELECT id FROM payroll_elements WHERE tenant_id=? AND code='NEW'", Long.class, a);
    batch(a, "{\"rowStatus\":\"D\",\"id\":" + custom + ",\"version\":99}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
  }

  @Test
  void updateDeleteUseChecksAndInputForgery() throws Exception {
    var t = UUID.randomUUID();
    batch(
            t,
            create("EDIT")
                .replace("}", ",\"system\":true,\"tenant_id\":\"" + UUID.randomUUID() + "\"}"))
        .andExpect(status().isOk());
    var values = list(t);
    assertThat(values)
        .anyMatch(row -> "EDIT".equals(row.get("code")) && !Boolean.TRUE.equals(row.get("system")));
    long id =
        jdbc.queryForObject(
            "SELECT id FROM payroll_elements WHERE tenant_id=? AND code='EDIT'", Long.class, t);
    String update =
        create("EDIT").replace("\"C\"", "\"U\"").replace("}", ",\"id\":" + id + ",\"version\":0}");
    batch(t, update).andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(1));
    batch(t, update)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    long structure =
        jdbc.queryForObject(
            "INSERT INTO payroll_structures(tenant_id,name,pay_type,pay_day_rule)"
                + " VALUES(?,'test','MONTHLY','THIS_MONTH_25') RETURNING id",
            Long.class,
            t);
    jdbc.update(
        "INSERT INTO payroll_structure_items(tenant_id,structure_id,element_id) VALUES(?,?,?)",
        t,
        structure,
        id);
    String deletion = "{\"rowStatus\":\"D\",\"id\":" + id + ",\"version\":1}";
    batch(t, deletion)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ELEMENT_IN_USE"));
    assertThat(
            jdbc.queryForObject(
                "SELECT use_yn FROM payroll_elements WHERE tenant_id=? AND id=?",
                String.class,
                t,
                id))
        .isEqualTo("Y");
    jdbc.update(
        "DELETE FROM payroll_structure_items WHERE tenant_id=? AND structure_id=?", t, structure);
    batch(t, deletion).andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(1));
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM payroll_elements WHERE tenant_id=? AND id=?",
                Long.class,
                t,
                id))
        .isZero();
    batch(t, create("EDIT")).andExpect(status().isOk());
  }

  @Test
  void validationRulesAndFilters() throws Exception {
    var t = UUID.randomUUID();
    batch(t, create("BAD").replace("\"PAYMENT\"", "\"DEDUCTION\""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("category"));
    batch(t, create("BAD").replace("}", ",\"taxable\":false}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].code").value("NONTAX_CODE_REQUIRED"));
    batch(t, create("BAD").replace("\"calcType\":\"FIXED\"", "\"calcType\":\"PERCENT\""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].code").value("CALC_RATE_REQUIRED"));
    list(t);
    mvc.perform(
            get("/payroll/elements")
                .param("kind", "DEDUCTION")
                .param("use", "true")
                .header("Authorization", token(t, "tenant", "payroll:getElements")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(6));
  }

  @Test
  void actualRoleSqlPermissionSets() throws Exception {
    String sql =
        new ClassPathResource("db/roles-payroll-service.sql")
            .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    var matcher = java.util.regex.Pattern.compile("ARRAY\\[([^]]+)\\]").matcher(sql);
    var tenant = UUID.randomUUID();
    for (int i = 0; i < 2; i++) {
      assertThat(matcher.find()).isTrue();
      String[] permissions = matcher.group(1).replace("'", "").split(",");
      String bearer = token(tenant, "tenant", permissions);
      mvc.perform(get("/payroll/elements").header("Authorization", bearer))
          .andExpect(status().isOk());
      mvc.perform(
              post("/payroll/elements/batch")
                  .header("Authorization", bearer)
                  .contentType("application/json")
                  .content("{\"rows\":[]}"))
          .andExpect(i == 0 ? status().isForbidden() : status().isOk());
    }
  }

  @Test
  void systemUpdateLocksAndQueryValidation() throws Exception {
    var tenant = UUID.randomUUID();
    list(tenant);
    long id =
        jdbc.queryForObject(
            "SELECT id FROM payroll_elements WHERE tenant_id=? AND code='BASE_PAY'",
            Long.class,
            tenant);
    String original =
        create("BASE_PAY")
            .replace("\"C\"", "\"U\"")
            .replace("}", ",\"id\":" + id + ",\"version\":0}");
    for (String body :
        List.of(
            original.replace("BASE_PAY", "RENAMED"),
            original
                .replace("\"PAYMENT\"", "\"DEDUCTION\"")
                .replace("\"category\":\"FIXED\"", "\"category\":\"OTHER\""),
            original.replace("\"calcType\":\"FIXED\"", "\"calcType\":\"PERCENT\",\"calcRate\":1")))
      batch(tenant, body)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("SYSTEM_ELEMENT_LOCKED"));
    mvc.perform(
            get("/payroll/elements")
                .param("kind", "UNKNOWN")
                .header("Authorization", token(tenant, "tenant", "payroll:getElements")))
        .andExpect(status().isBadRequest());
  }

  @Test
  void deleteRollbackAndAllReferenceTables() throws Exception {
    var t = UUID.randomUUID();
    batch(t, create("FREE") + "," + create("USED")).andExpect(status().isOk());
    long free =
        jdbc.queryForObject(
            "SELECT id FROM payroll_elements WHERE tenant_id=? AND code='FREE'", Long.class, t);
    long used =
        jdbc.queryForObject(
            "SELECT id FROM payroll_elements WHERE tenant_id=? AND code='USED'", Long.class, t);
    long structure =
        jdbc.queryForObject(
            "INSERT INTO payroll_structures(tenant_id,name,pay_type,pay_day_rule)"
                + " VALUES(?,'s','MONTHLY','THIS_MONTH_25') RETURNING id",
            Long.class,
            t);
    long assignment =
        jdbc.queryForObject(
            "INSERT INTO"
                + " payroll_assignments(tenant_id,employee_id,structure_id,input_mode,base_amount,start_date)"
                + " VALUES(?,1,?,'MONTHLY',1,current_date) RETURNING id",
            Long.class,
            t,
            structure);
    jdbc.update(
        "INSERT INTO payroll_assignment_items(tenant_id,assignment_id,element_id,action,amount)"
            + " VALUES(?,?,?,'ADD',1)",
        t,
        assignment,
        used);
    String d1 = "{\"rowStatus\":\"D\",\"id\":" + free + ",\"version\":0}";
    String d2 = "{\"rowStatus\":\"D\",\"id\":" + used + ",\"version\":0}";
    batch(t, d1 + "," + d2)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ELEMENT_IN_USE"));
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM payroll_elements WHERE tenant_id=? AND id IN (?,?) AND"
                    + " use_yn='Y'",
                Long.class,
                t,
                free,
                used))
        .isEqualTo(2);
    jdbc.update("DELETE FROM payroll_assignment_items WHERE tenant_id=? AND element_id=?", t, used);
    long run =
        jdbc.queryForObject(
            "INSERT INTO payroll_runs(tenant_id,name,pay_month,pay_date,period_from,period_to)"
                + " VALUES(?,'r','2026-12',current_date,current_date,current_date) RETURNING id",
            Long.class,
            t);
    long line =
        jdbc.queryForObject(
            "INSERT INTO payroll_run_lines(tenant_id,run_id,employee_id,emp_no,employee_name)"
                + " VALUES(?,?,1,'e','n') RETURNING id",
            Long.class,
            t,
            run);
    jdbc.update(
        "INSERT INTO"
            + " payroll_run_line_items(tenant_id,line_id,element_id,element_name,kind,taxable_yn,calculated_amount,amount)"
            + " VALUES(?,?,?,'n','PAYMENT','Y',1,1)",
        t,
        line,
        used);
    batch(t, d2)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ELEMENT_IN_USE"));
    assertThat(
            jdbc.queryForObject(
                "SELECT use_yn FROM payroll_elements WHERE tenant_id=? AND id=?",
                String.class,
                t,
                used))
        .isEqualTo("Y");
  }
}

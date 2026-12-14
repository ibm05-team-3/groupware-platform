package com.goodlifecoder.groupware.support;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.DynamicPropertyRegistry;

/** GP-35와 GP-39가 클래스별 임시 PostgreSQL 스키마와 메모리 JWT 키를 만드는 공통 테스트 도구. */
public final class PayrollPostgresTestSupport {
  private static final String KEY_ID = "es256-2026";
  private static final String URL =
      System.getenv().getOrDefault("PAYROLL_TEST_URL", "jdbc:postgresql://localhost:5432/payroll_service");
  private static final String USER = System.getenv().getOrDefault("PAYROLL_TEST_USER", "payroll_service");
  private static final String PASSWORD = System.getenv("PAYROLL_TEST_PASSWORD");

  private final String schema;
  private final ECKey key;
  private boolean schemaCreated;

  public PayrollPostgresTestSupport(String issue) {
    schema = issue + "_" + UUID.randomUUID().toString().replace("-", "");
    try {
      key = new ECKeyGenerator(Curve.P_256).keyID(KEY_ID).generate();
    } catch (JOSEException exception) {
      throw new ExceptionInInitializerError(exception);
    }
  }

  /** 빈 스키마에 제품과 같은 02 SQL을 적용하고 DataSource와 운영 검증용 공개 키를 테스트에 주입한다. */
  public void configure(DynamicPropertyRegistry properties, String... seedScripts) throws Exception {
    try (var connection = DriverManager.getConnection(URL, USER, PASSWORD);
        var statement = connection.createStatement()) {
      statement.execute("CREATE SCHEMA " + schema);
      schemaCreated = true;
      statement.execute("SET search_path TO " + schema);
      ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/02-schema.sql"));
      for (String script : seedScripts) {
        ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/" + script));
      }
    }
    String schemaUrl = URL + (URL.contains("?") ? "&" : "?") + "currentSchema=" + schema;
    properties.add("spring.datasource.url", () -> schemaUrl);
    properties.add("spring.datasource.username", () -> USER);
    properties.add("spring.datasource.password", () -> PASSWORD);
    String pem = "-----BEGIN PUBLIC KEY-----\n"
        + Base64.getEncoder().encodeToString(key.toPublicJWK().toECPublicKey().getEncoded())
        + "\n-----END PUBLIC KEY-----";
    properties.add("auth.access-token-public", () -> pem);
  }

  /** 테스트 클래스가 만든 스키마만 제거한다. */
  public void clean() throws SQLException {
    if (!schemaCreated) return;
    try (var connection = DriverManager.getConnection(URL, USER, PASSWORD);
        var statement = connection.createStatement()) {
      statement.execute("DROP SCHEMA " + schema + " CASCADE");
    }
  }

  /** 요청을 실제 보안 필터로 검증할 수 있도록 팀 클레임 형식의 ES256 토큰을 생성한다. */
  public String token(UUID tenant, String context, String... permissions) throws JOSEException {
    return tokenFor(tenant, context, "test-member", permissions);
  }

  /** 감사 이력이 JWT의 회원 UUID를 쓰는 API도 같은 테스트 서명 키로 호출한다. */
  public String tokenFor(UUID tenant, String context, String subject, String... permissions) throws JOSEException {
    var claims = new JWTClaimsSet.Builder().issuer("user-service").subject(subject)
        .claim("context", context).claim("permissions", List.of(permissions))
        .expirationTime(Date.from(Instant.now().plusSeconds(300)));
    if (tenant != null) claims.claim("tenant_id", tenant.toString());
    var signed = new SignedJWT(
        new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(KEY_ID).build(), claims.build());
    signed.sign(new ECDSASigner(key));
    return "Bearer " + signed.serialize();
  }
}

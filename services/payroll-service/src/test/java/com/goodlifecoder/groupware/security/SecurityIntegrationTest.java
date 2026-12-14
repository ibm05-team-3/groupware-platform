package com.goodlifecoder.groupware.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * [테스트] 실제 임시 ES256 키로 서명한 Bearer → dev-auth Decoder → MockMvc 인가를 검증한다. 테스트 전용 Controller만 등록하므로
 * 서비스에는 기능 API가 추가되지 않는다.
 */
@WebMvcTest(
    controllers = SecurityIntegrationTest.ProbeController.class,
    properties = {
      "spring.cloud.config.enabled=false",
      "spring.cloud.bus.enabled=false",
      "eureka.client.enabled=false"
    })
@Import({
  SecurityConfig.class,
  TenantJwtAuthenticationConverter.class,
  SecurityProblemHandler.class,
  PermissionChecker.class,
  DevJwtConfig.class,
  ProductionJwtConfig.class,
  SecurityIntegrationTest.ProbeController.class
})
@ActiveProfiles("dev-auth")
class SecurityIntegrationTest {
  private static final String TENANT_A = "11111111-1111-1111-1111-111111111111";
  private static final String TENANT_B = "22222222-2222-2222-2222-222222222222";
  private static final ECKey KEY;
  private static final String PEM;
  private static final Path PUBLIC_KEY;

  static {
    try {
      KEY = new ECKeyGenerator(Curve.P_256).generate();
      PEM =
          "-----BEGIN PUBLIC KEY-----\n"
              + Base64.getEncoder().encodeToString(KEY.toECPublicKey().getEncoded())
              + "\n-----END PUBLIC KEY-----\n";
      PUBLIC_KEY = Files.createTempFile("payroll-test-public-", ".pem");
      Files.writeString(PUBLIC_KEY, PEM);
      PUBLIC_KEY.toFile().deleteOnExit();
    } catch (Exception exception) {
      throw new ExceptionInInitializerError(exception);
    }
  }

  @Autowired MockMvc mvc;
  @Autowired JwtDecoder decoder;

  /** 테스트 임시 공개 키 경로만 dev-auth에 전달한다. 비밀 키는 메모리에만 둔다. */
  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("DEV_JWT_PUBLIC_KEY", () -> PUBLIC_KEY.toString());
  }

  @Test
  void noTokenIs401WithProblemDetail() throws Exception {
    mvc.perform(get("/payroll/test/tenant"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
        .andExpect(header().string("WWW-Authenticate", "Bearer"))
        .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
  }

  @Test
  void accountIs403EvenWithPayrollPermission() throws Exception {
    mvc.perform(
            get("/payroll/test/tenant")
                .header("Authorization", bearer("account", null, List.of("payroll:*"))))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
  }

  @Test
  void devAuthTokenIs200AndClaimsBecomeTenantContext() throws Exception {
    mvc.perform(
            get("/payroll/test/tenant")
                .header("Authorization", bearer("tenant", TENANT_A, List.of())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tenantId").value(TENANT_A))
        .andExpect(jsonPath("$.userId").value("member-1"));
  }

  @Test
  void requestTenantCannotOverrideEitherToken() throws Exception {
    mvc.perform(
            get("/payroll/test/tenant")
                .param("tenant_id", TENANT_B)
                .param("tenantId", TENANT_B)
                .header("Authorization", bearer("tenant", TENANT_A, List.of())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tenantId").value(TENANT_A));
    mvc.perform(
            get("/payroll/test/tenant")
                .param("tenant_id", TENANT_A)
                .header("Authorization", bearer("tenant", TENANT_B, List.of())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tenantId").value(TENANT_B));
  }

  @Test
  void securityContextDoesNotLeakToNextRequest() throws Exception {
    mvc.perform(
            get("/payroll/test/tenant")
                .header("Authorization", bearer("tenant", TENANT_A, List.of())))
        .andExpect(status().isOk());
    mvc.perform(get("/payroll/test/tenant")).andExpect(status().isUnauthorized());
  }

  @Test
  void missingPermissionIs403() throws Exception {
    mvc.perform(
            get("/payroll/test/secured")
                .header("Authorization", bearer("tenant", TENANT_A, List.of())))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
  }

  @Test
  void exactAndPayrollWildcardPermissionsAreAccepted() throws Exception {
    for (String permission : List.of("payroll:readElements", "payroll:*")) {
      mvc.perform(
              get("/payroll/test/secured")
                  .header("Authorization", bearer("tenant", TENANT_A, List.of(permission))))
          .andExpect(status().isOk());
    }
  }

  @Test
  void otherServiceAndGlobalWildcardsCannotGrantPayrollPermission() throws Exception {
    for (String permission : List.of("hr:*", "*:*", "*", "payroll:read*")) {
      mvc.perform(
              get("/payroll/test/secured")
                  .header("Authorization", bearer("tenant", TENANT_A, List.of(permission))))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void platformIsAllowedOnlyOnPlatformPaths() throws Exception {
    String token = bearer("platform", null, List.of("payroll:readElements"));
    mvc.perform(get("/platform/payroll/test").header("Authorization", token))
        .andExpect(status().isOk());
    mvc.perform(get("/payroll/test/tenant").header("Authorization", token))
        .andExpect(status().isForbidden());
    mvc.perform(
            get("/platform/payroll/test")
                .header("Authorization", bearer("tenant", TENANT_A, List.of("payroll:*"))))
        .andExpect(status().isForbidden());
    mvc.perform(
            get("/platform/payroll/test")
                .header("Authorization", bearer("account", null, List.of())))
        .andExpect(status().isForbidden());
  }

  @Test
  void missingAndMalformedTenantIdsAre401() throws Exception {
    for (String tenant : List.of("", "not-a-uuid")) {
      mvc.perform(
              get("/payroll/test/tenant")
                  .header("Authorization", bearer("tenant", tenant, List.of())))
          .andExpect(status().isUnauthorized());
    }
    mvc.perform(
            get("/payroll/test/tenant").header("Authorization", bearer("tenant", null, List.of())))
        .andExpect(status().isForbidden());
  }

  @Test
  void permissionsMustBeAnArray() throws Exception {
    String token = sign(claims("tenant", TENANT_A).claim("permissions", "payroll:*").build(), KEY);
    mvc.perform(get("/payroll/test/secured").header("Authorization", "Bearer " + token))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void badSignatureIssuerExpiryAndFutureNotBeforeAre401() throws Exception {
    var claims = claims("tenant", TENANT_A);
    var foreignKey = new ECKeyGenerator(Curve.P_256).generate();
    List<String> invalid =
        List.of(
            sign(claims.build(), foreignKey),
            sign(claims("tenant", TENANT_A).issuer("other-service").build(), KEY),
            sign(
                claims("tenant", TENANT_A)
                    .expirationTime(Date.from(Instant.now().minusSeconds(300)))
                    .build(),
                KEY),
            sign(
                claims("tenant", TENANT_A)
                    .notBeforeTime(Date.from(Instant.now().plusSeconds(300)))
                    .build(),
                KEY),
            sign(claims("tenant", TENANT_A).expirationTime(null).build(), KEY));
    for (String token : invalid) {
      mvc.perform(get("/payroll/test/tenant").header("Authorization", "Bearer " + token))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }
  }

  @Test
  void hs256IsRejected() throws Exception {
    var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims("tenant", TENANT_A).build());
    jwt.sign(new MACSigner(new byte[32]));
    mvc.perform(get("/payroll/test/tenant").header("Authorization", "Bearer " + jwt.serialize()))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void devProfileRegistersOnlyDevDecoder() {
    assertThat(decoder).isNotNull();
    new ApplicationContextRunner()
        .withUserConfiguration(DevJwtConfig.class, ProductionJwtConfig.class)
        .withPropertyValues(
            "spring.profiles.active=dev-auth",
            "DEV_JWT_PUBLIC_KEY=" + PUBLIC_KEY,
            "auth.access-token-issuer=user-service")
        .run(
            context -> {
              assertThat(context).hasSingleBean(JwtDecoder.class);
              assertThat(context).hasBean("devJwtDecoder").doesNotHaveBean("jwtDecoder");
            });
  }

  @Test
  void productionNeverLoadsDevDecoderEvenIfDevKeyVariableExists() {
    new ApplicationContextRunner()
        .withUserConfiguration(DevJwtConfig.class, ProductionJwtConfig.class)
        .withPropertyValues(
            "spring.profiles.active=prod",
            "DEV_JWT_PUBLIC_KEY=nonexistent.pem",
            "auth.access-token-public=" + PEM,
            "auth.access-token-issuer=user-service")
        .run(
            context -> {
              assertThat(context).hasSingleBean(JwtDecoder.class);
              assertThat(context).hasBean("jwtDecoder").doesNotHaveBean("devJwtDecoder");
            });
  }

  /** テスト用 클레임 → 실제 ES256 서명 → Bearer 헤더. */
  private static String bearer(String context, String tenant, List<String> permissions)
      throws JOSEException {
    return "Bearer " + sign(claims(context, tenant).claim("permissions", permissions).build(), KEY);
  }

  @Test
  void missingKidIsRejected() throws Exception {
    var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims("tenant", TENANT_A).build());
    jwt.sign(new ECDSASigner(KEY));
    mvc.perform(get("/payroll/test/tenant").header("Authorization", "Bearer " + jwt.serialize()))
        .andExpect(status().isUnauthorized());
  }

  /** 테스트 기본 클레임: 회사 키는 JWT에만 넣고 요청 값으로 전달하지 않는다. */
  private static JWTClaimsSet.Builder claims(String context, String tenant) {
    var builder =
        new JWTClaimsSet.Builder()
            .issuer("user-service")
            .subject("member-1")
            .issueTime(new Date())
            .expirationTime(Date.from(Instant.now().plusSeconds(300)))
            .claim("context", context)
            .claim("permissions", List.of());
    if (tenant != null) builder.claim("tenant_id", tenant);
    return builder;
  }

  /** 테스트 비밀 키(메모리) → 서명. 운영 파일·설정에 비밀 키를 쓰지 않는다. */
  private static String sign(JWTClaimsSet claims, ECKey key) throws JOSEException {
    var token =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.ES256).keyID("es256-2026").build(), claims);
    token.sign(new ECDSASigner(key));
    return token.serialize();
  }

  /** 테스트 소스에만 존재하는 경로: 인증 주체 전달과 메서드 권한을 관찰한다. */
  @RestController
  static class ProbeController {
    /** JWT → 현재 컨텍스트 → 테스트 응답. 쿼리의 tenant_id는 참조하지 않는다. */
    @GetMapping("/payroll/test/tenant")
    TenantContext tenant() {
      return TenantContext.current();
    }

    /** 경로 인가 이후 정확한 급여 권한 또는 payroll:*가 있어야 호출된다. */
    @GetMapping("/payroll/test/secured")
    @PreAuthorize("@perm.has('payroll:readElements')")
    Map<String, Boolean> secured() {
      return Map.of("ok", true);
    }

    /** 본사 전용 경로도 급여 권한이 있어야 통과한다. */
    @GetMapping("/platform/payroll/test")
    @PreAuthorize("@perm.has('payroll:readElements')")
    Map<String, Boolean> platform() {
      return Map.of("ok", true);
    }
  }
}

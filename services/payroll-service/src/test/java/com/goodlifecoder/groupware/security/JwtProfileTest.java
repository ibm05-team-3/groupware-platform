package com.goodlifecoder.groupware.security;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import static org.assertj.core.api.Assertions.assertThat;

/** Spring 프로필 선택 → 운영에서 개발 키가 사용되지 않는 경계를 검증한다. */
class JwtProfileTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ProductionJwtConfig.class, DevJwtConfig.class)
            .withPropertyValues("auth.access-token-issuer=user-service");

    @Test
    void productionIgnoresDevKeyAndUsesOnlyProductionDecoder() throws Exception {
        String pem = "-----BEGIN PUBLIC KEY-----\n" + Base64.getEncoder().encodeToString(
                new ECKeyGenerator(Curve.P_256).generate().toECPublicKey().getEncoded()) + "\n-----END PUBLIC KEY-----";
        runner.withPropertyValues("spring.profiles.active=prod", "auth.access-token-public=" + pem,
                        "DEV_JWT_PUBLIC_KEY=does-not-exist.pem")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(JwtDecoder.class)
                            .hasBean("jwtDecoder").doesNotHaveBean("devJwtDecoder");
                });
    }

    @Test
    void productionDoesNotFallBackToDevKey() {
        runner.withPropertyValues("spring.profiles.active=prod", "auth.access-token-public=",
                        "DEV_JWT_PUBLIC_KEY=does-not-exist.pem")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void devProfileRequiresAnExistingPublicKeyFile() {
        runner.withPropertyValues("spring.profiles.active=dev-auth", "DEV_JWT_PUBLIC_KEY=does-not-exist.pem")
                .run(context -> assertThat(context).hasFailed());
    }
}

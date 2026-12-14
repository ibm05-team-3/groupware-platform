package com.goodlifecoder.groupware.hr.common.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccessTokenVerifierTest {

    private final AccessTokenVerifier verifier = new AccessTokenVerifier(TestTokens.PUBLIC_KEY_PEM, "user-service");
    private final UUID user = UUID.randomUUID();
    private final UUID tenant = UUID.randomUUID();

    @Test
    @DisplayName("정상 토큰: sub·tenant_id·permissions 를 읽고, hr:* 는 hr 권한 전부")
    void valid() {
        AccessToken token = verifier.verify(TestTokens.token(user, tenant, "hr:*", "payroll:read"));
        assertEquals(user, token.userId());
        assertEquals(tenant, token.tenantId());
        assertEquals(Set.of("hr:*", "payroll:read"), token.permissions());
        assertTrue(token.hasPermission("hr:getMyId"));
        assertFalse(verifier.verify(TestTokens.token(user, tenant, "payroll:*")).hasPermission("hr:getMyId"));
    }

    @Test
    @DisplayName("거절: 다른 키 서명, 만료, 다른 발급자, alg 바꿔치기, 서명 없음, 내용 위조, 형식 오류")
    void rejected() {
        Instant later = Instant.now().plusSeconds(900);
        assertInvalid(TestTokens.sign(TestTokens.newKeyPair().getPrivate(), "ES256", "user-service", user, tenant, later));
        assertInvalid(TestTokens.sign(TestTokens.KEYS.getPrivate(), "ES256", "user-service", user, tenant, Instant.now().minusSeconds(1)));
        assertInvalid(TestTokens.sign(TestTokens.KEYS.getPrivate(), "ES256", "evil-service", user, tenant, later));
        assertInvalid(TestTokens.sign(TestTokens.KEYS.getPrivate(), "HS256", "user-service", user, tenant, later));

        String valid = TestTokens.token(user, tenant, "hr:getMyId");
        String[] parts = valid.split("\\.");
        assertInvalid(parts[0] + "." + parts[1] + ".");
        String forged = TestTokens.base64(("{\"iss\":\"user-service\",\"sub\":\"" + user + "\",\"permissions\":[\"hr:*\"],\"exp\":"
                + later.getEpochSecond() + "}").getBytes(StandardCharsets.UTF_8));
        assertInvalid(parts[0] + "." + forged + "." + parts[2]);
        assertInvalid("not-a-token");
        assertInvalid("a.b.c");
    }

    private void assertInvalid(String token) {
        assertThrows(InvalidAccessTokenException.class, () -> verifier.verify(token));
    }
}

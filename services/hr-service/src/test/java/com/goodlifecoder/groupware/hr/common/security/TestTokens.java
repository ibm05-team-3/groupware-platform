package com.goodlifecoder.groupware.hr.common.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** 테스트용 ES256 키와 토큰 발급 (user-service 가 하는 일을 흉내). 운영 키는 쓰지 않는다 */
public final class TestTokens {

    public static final KeyPair KEYS = newKeyPair();
    public static final String PUBLIC_KEY_PEM = "-----BEGIN PUBLIC KEY-----"
            + Base64.getEncoder().encodeToString(KEYS.getPublic().getEncoded()) + "-----END PUBLIC KEY-----";

    private TestTokens() {}

    public static String token(UUID userId, UUID tenantId, String... permissions) {
        return sign(KEYS.getPrivate(), "ES256", "user-service", userId, tenantId, Instant.now().plusSeconds(900), permissions);
    }

    static String sign(PrivateKey key, String alg, String issuer, UUID userId, UUID tenantId, Instant exp, String... permissions) {
        String header = "{\"alg\":\"" + alg + "\",\"typ\":\"JWT\"}";
        String payload = "{\"iss\":\"" + issuer + "\",\"sub\":\"" + userId + "\",\"context\":\"tenant\""
                + (tenantId == null ? "" : ",\"tenant_id\":\"" + tenantId + "\"")
                + ",\"permissions\":[" + List.of(permissions).stream().map(p -> "\"" + p + "\"").collect(Collectors.joining(",")) + "]"
                + ",\"exp\":" + exp.getEpochSecond() + "}";
        String signingInput = base64(header.getBytes(StandardCharsets.UTF_8)) + "." + base64(payload.getBytes(StandardCharsets.UTF_8));
        try {
            Signature signature = Signature.getInstance("SHA256withECDSAinP1363Format");
            signature.initSign(key);
            signature.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + base64(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String base64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static KeyPair newKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}

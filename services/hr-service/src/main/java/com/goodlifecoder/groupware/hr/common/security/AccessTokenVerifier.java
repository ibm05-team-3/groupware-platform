package com.goodlifecoder.groupware.hr.common.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * user-service 가 발급한 액세스 토큰(JWT) 검증. 팀 규칙: 공개 키로 ES256 서명, 발급자, 만료를 확인한다 (게이트웨이 검사로 대신하지 않음).
 * 비밀 키는 user-service 만 가진다 → 여기는 공개 키만 받는다.
 * alg 는 ES256 만 받는다: 헤더의 alg 를 믿고 검증 방식을 고르면 "alg=none" 같은 위조 토큰이 통과한다.
 */
@Component
public class AccessTokenVerifier {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final PublicKey publicKey;
    private final String issuer;

    public AccessTokenVerifier(@Value("${auth.access-token-public}") String publicKeyPem,
                               @Value("${auth.access-token-issuer}") String issuer) {
        this.publicKey = parsePublicKey(publicKeyPem);
        this.issuer = issuer;
    }

    public AccessToken verify(String token) {
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3) {
            throw new InvalidAccessTokenException("토큰 형식이 올바르지 않습니다.");
        }
        try {
            if (!"ES256".equals(decode(parts[0]).path("alg").asString())) {
                throw new InvalidAccessTokenException("지원하지 않는 서명 방식입니다.");
            }
            // JWT 의 ES256 서명은 r||s 64바이트(P1363) 형식이라 DER 이 아닌 P1363 검증기를 쓴다
            Signature signature = Signature.getInstance("SHA256withECDSAinP1363Format");
            signature.initVerify(publicKey);
            signature.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            if (!signature.verify(Base64.getUrlDecoder().decode(parts[2]))) {
                throw new InvalidAccessTokenException("토큰 서명이 올바르지 않습니다.");
            }
            JsonNode payload = decode(parts[1]);
            if (!issuer.equals(payload.path("iss").asString())) {
                throw new InvalidAccessTokenException("토큰 발급자가 올바르지 않습니다.");
            }
            if (!payload.path("exp").isNumber() || payload.path("exp").asLong() <= Instant.now().getEpochSecond()) {
                throw new InvalidAccessTokenException("토큰이 만료되었습니다.");
            }
            Set<String> permissions = new HashSet<>();
            payload.path("permissions").forEach(p -> permissions.add(p.asString()));
            String tenantId = payload.path("tenant_id").asString(null);
            return new AccessToken(UUID.fromString(payload.path("sub").asString()),
                    tenantId == null ? null : UUID.fromString(tenantId),
                    payload.path("context").asString(null),
                    Set.copyOf(permissions));
        } catch (InvalidAccessTokenException e) {
            throw e;
        } catch (RuntimeException | GeneralSecurityException e) { // base64·JSON·UUID 형식 오류, 서명 길이 오류 등
            throw new InvalidAccessTokenException("토큰을 읽을 수 없습니다.");
        }
    }

    private static JsonNode decode(String part) {
        return JSON.readTree(Base64.getUrlDecoder().decode(part));
    }

    /** "-----BEGIN PUBLIC KEY-----MFkw...-----END PUBLIC KEY-----" (한 줄이든 여러 줄이든) */
    private static PublicKey parsePublicKey(String pem) {
        String base64 = pem.replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s", "");
        try {
            return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("auth.access-token-public 공개 키를 읽을 수 없습니다.", e); // 설정 오류는 기동 때 바로 알린다
        }
    }
}

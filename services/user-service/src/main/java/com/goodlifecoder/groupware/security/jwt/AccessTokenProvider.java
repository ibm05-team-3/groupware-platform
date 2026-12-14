package com.goodlifecoder.groupware.security.jwt;

import com.goodlifecoder.groupware.security.config.AuthProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.*;

/**
 * ES256 액세스 토큰 발급. subject 는 회원 번호 문자열이다.
 * context 는 tenant, account, platform 중 하나다. permissions 에는 서비스:API 를 싣는다.
 * 테넌트 소속 토큰만 tenant_id 를 가진다.
 *
 * @author 조휘재
 * 작성일: 2026-11-23
 */
@Component
@RequiredArgsConstructor
public class AccessTokenProvider {

    private final AuthProperties authProperties;
    private JwtEncoder jwtEncoder;
    private JwtDecoder jwtDecoder;
    private JwsHeader header;

    /** context 와 권한을 클레임으로 넣어 서명한다. 회사 안 토큰만 tenant_id 를 넣는다. */
    public String issueAccessToken(String sub, AccessTokenClaims accessClaims) {
        Instant now = Instant.now();
        AccessTokenClaims claims = accessClaims == null ? AccessTokenClaims.account() : accessClaims;

        JwtClaimsSet.Builder builder = JwtClaimsSet.builder()
                .subject(sub)
                .issuedAt(now)
                .expiresAt(now.plus(authProperties.accessTokenExpiration()))
                .id(UUID.randomUUID().toString())
                .issuer(authProperties.accessTokenIssuer())
                .claim("context", claims.context().claim())
                .claim("permissions", claims.permissions());
        if (claims.tenantId() != null) {
            builder.claim("tenant_id", claims.tenantId().toString());
        }

        return jwtEncoder.encode(JwtEncoderParameters.from(header, builder.build()))
                .getTokenValue();
    }

    /**
     * 저장된 액세스 토큰의 permissions 를 읽는다.
     * 서명, 발급자, 만료가 맞지 않으면 비운다.
     */
    public Optional<List<String>> permissions(String token) {
        return verify(token).map(VerifiedAccessToken::permissions);
    }

    /**
     * 서명, 발급자, 만료가 맞는 토큰의 회원, 권한, tenant_id 를 읽는다.
     * 회원이 UUID 가 아니거나 tenant_id 가 없으면 그 값은 null 이다. 클레임을 읽지 못하면 비운다.
     */
    public Optional<VerifiedAccessToken> verify(String token) {
        if (token == null || token.isBlank() || jwtDecoder == null) {
            return Optional.empty();
        }
        try {
            Jwt jwt = jwtDecoder.decode(token);
            List<String> permissions = jwt.getClaimAsStringList("permissions");
            return Optional.of(new VerifiedAccessToken(
                    userId(jwt.getSubject()),
                    permissions == null ? List.of() : List.copyOf(permissions),
                    tenantId(jwt.getClaimAsString("tenant_id"))));
        } catch (RuntimeException ex) {
            return Optional.empty();
        }
    }

    /** tenant_id 가 없으면 null. UUID 가 아니면 토큰을 읽을 수 없는 것으로 본다. */
    private static UUID tenantId(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) {
            return null;
        }
        return UUID.fromString(tenantId);
    }

    /** 회원 번호가 UUID 가 아니면 null. 권한만 읽는 호출은 이 값을 쓰지 않는다. */
    private static UUID userId(String subject) {
        if (subject == null || subject.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(subject);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /** 확인한 액세스 토큰. 회사 밖 토큰은 tenantId 가 없고, 회원이 UUID 가 아니면 userId 가 없다. */
    public record VerifiedAccessToken(UUID userId, List<String> permissions, UUID tenantId) {

        /** 회원 번호가 필요 없는 기존 호출. userId 는 비운다. */
        public VerifiedAccessToken(List<String> permissions, UUID tenantId) {
            this(null, permissions, tenantId);
        }
    }

    /** 설정 PEM 으로 인코더와 서명 헤더를 준비한다. */
    @PostConstruct
    public void init() throws Exception {
        ECPublicKey publicKey = jwtPublicKey();
        jwtEncoder = jwtEncoder(publicKey, jwtPrivateKey());
        jwtDecoder = jwtDecoder(publicKey);
        header = jwsHeader();
    }

    /** 서명, 발급자, 만료를 확인하는 디코더. Bearer 인증이 이 디코더를 쓴다. */
    public JwtDecoder accessTokenDecoder() {
        return jwtDecoder;
    }

    /** 공개키로 ES256 서명, 발급자, 만료를 확인한다. */
    private JwtDecoder jwtDecoder(ECPublicKey publicKey) {
        ECKey jwk = new ECKey.Builder(Curve.P_256, publicKey)
                .keyID(authProperties.accessTokenKeyId())
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.ES256)
                .build();
        NimbusJwtDecoder decoder = NimbusJwtDecoder
                .withJwkSource(new ImmutableJWKSet<>(new JWKSet(jwk)))
                .jwsAlgorithm(SignatureAlgorithm.ES256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(),
                new JwtIssuerValidator(authProperties.accessTokenIssuer())));
        return decoder;
    }

    /** 공개키 PEM 을 읽는다. */
    private ECPublicKey jwtPublicKey() throws Exception {
        String pem = authProperties.accessTokenPublic();
        String body = pem.replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s", "");
        X509EncodedKeySpec spec = new X509EncodedKeySpec(Base64.getDecoder().decode(body));
        return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(spec);
    }

    /** 개인키 PEM 을 읽는다. */
    private ECPrivateKey jwtPrivateKey() throws Exception {
        String pem = authProperties.accessTokenPrivate();
        String body = pem.replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        var spec = new PKCS8EncodedKeySpec(Base64.getDecoder().decode(body));
        return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(spec);
    }

    /** P-256 JWK 로 ES256 인코더를 만든다. */
    JwtEncoder jwtEncoder(ECPublicKey publicKey, ECPrivateKey privateKey) {
        ECKey jwk = new ECKey.Builder(Curve.P_256, publicKey)
                .privateKey(privateKey)
                .keyID(authProperties.accessTokenKeyId())
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.ES256)
                .build();

        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
    }

    /** kid 를 붙인 ES256 헤더. */
    private JwsHeader jwsHeader() {
        return JwsHeader.with(SignatureAlgorithm.ES256)
                .keyId(authProperties.accessTokenKeyId())
                .build();
    }
}
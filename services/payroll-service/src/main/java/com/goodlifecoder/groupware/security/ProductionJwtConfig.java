package com.goodlifecoder.groupware.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * [클래스] ProductionJwtConfig — Config 또는 JWT_PUBLIC_KEY의 user-service 공개 키로 재검증한다.
 * 호출: Spring 컨텍스트 → JwtDecoderFactory → SecurityConfig. 개발 키 환경 변수는 읽지 않는다.
 */
@Configuration(proxyBeanMethods = false)
@Profile("!dev-auth")
public class ProductionJwtConfig {

    /** Config의 팀 인증 설정 → 운영 Decoder. 공개 키가 비어 있으면 시작을 중단한다. */
    @Bean
    JwtDecoder jwtDecoder(@Value("${auth.access-token-public}") String pem,
                          @Value("${auth.access-token-issuer}") String issuer,
                          @Value("${auth.access-token-key-id:es256-2026}") String keyId) {
        return JwtDecoderFactory.create(pem, issuer, keyId);
    }
}

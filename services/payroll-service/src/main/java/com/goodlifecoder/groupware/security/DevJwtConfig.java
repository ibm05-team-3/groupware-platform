package com.goodlifecoder.groupware.security;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * [클래스] DevJwtConfig — 로컬 단독 테스트의 EC 공개 키 파일을 읽는다.
 * 호출: dev-auth Spring 컨텍스트 → JwtDecoderFactory → Resource Server.
 * dev-auth에서만 Bean이 생성된다. 파일 경로만 받고 키 내용·개인 키를 로그에 쓰지 않는다.
 */
@Configuration(proxyBeanMethods = false)
@Profile("dev-auth")
public class DevJwtConfig {

    /** DEV_JWT_PUBLIC_KEY(PEM 파일 경로) → ES256 Decoder. 파일이 없거나 잘못된 키면 기동 실패. */
    @Bean
    JwtDecoder devJwtDecoder(@Value("${DEV_JWT_PUBLIC_KEY}") String publicKeyPath,
                             @Value("${auth.access-token-issuer}") String issuer,
                             @Value("${auth.access-token-key-id:es256-2026}") String keyId) throws IOException {
        return JwtDecoderFactory.create(Files.readString(Path.of(publicKeyPath)), issuer, keyId);
    }
}

package com.goodlifecoder.groupware.security.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * auth.* JWT 검증 설정 바인딩.
 * api-gateway의 AuthProperties와 동일한 프로퍼티 이름을 사용한다.
 */
@ConfigurationProperties(prefix = "auth")
public record AuthProperties(
        String accessTokenPublic,
        String accessTokenKeyId,
        String accessTokenIssuer
) {
}
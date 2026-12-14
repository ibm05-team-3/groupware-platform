package com.goodlifecoder.groupware.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * app.* 설정. tenant-web 주소와 세션·소셜 쿠키를 묶는다.
 *
 * @author 조휘재
 * 작성일: 2026-11-23
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        TenantWeb tenantWeb,
        Cookie cookie
) {
    /**
     * 브라우저가 tenant-web 으로 돌아오는 기준 주소.
     * 소셜 로그인 복귀와 메일 속 화면 링크가 이 주소로 시작한다.
     *
     * @author 조휘재
     * 작성일: 2026-11-23
     */
    public record TenantWeb(
            @DefaultValue("http://lvh.me:5173") String baseUrl
    ) {
        public TenantWeb {
            if (baseUrl == null || baseUrl.isBlank()) {
                baseUrl = "http://lvh.me:5173";
            } else if (baseUrl.endsWith("/")) {
                baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
            }
        }

        /** 비밀번호 재설정 화면. 토큰은 쿼리로만 붙인다. */
        public String passwordResetUrl(String token) {
            return baseUrl + "/password-reset?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
        }

        /** 초대 수락 화면. 토큰은 쿼리로만 붙인다. */
        public String invitationUrl(String token) {
            return baseUrl + "/invitations/accept?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
        }
    }

    /**
     * sessionCookieName is the HttpOnly session cookie name.
     * The cookie value is a session id. Access and refresh tokens stay on the server.
     * oauthTransactionName is the short-lived cookie used by every social provider
     * while the browser is at the provider. Its value is a Redis key id.
     *
     * @author 조휘재
     * 작성일: 2026-11-23
     */
    public record Cookie(
            boolean secure,
            String sameSite,
            @DefaultValue("") String domain,
            String sessionCookieName,
            @DefaultValue("oauth_tx") String oauthTransactionName,
            @DefaultValue("10m") Duration oauthTransactionMaxAge
    ) {}
}
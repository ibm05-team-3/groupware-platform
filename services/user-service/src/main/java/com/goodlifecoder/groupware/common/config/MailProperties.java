package com.goodlifecoder.groupware.common.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * app.mail.enabled 는 환경변수 MAIL_ENABLED 를 본다.
 * 발송 주소와 SMTP 비밀번호는 MAIL_USERNAME, MAIL_APP_PASSWORD 이다.
 * 화면으로 돌아가는 링크는 app.tenant-web.base-url 로 만든다.
 *
 * @author 조휘재
 * 작성일: 2026-11-23
 */
@ConfigurationProperties(prefix = "app.mail")
public record MailProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("") String from,
        @DefaultValue("Groupware") String fromName,
        @DefaultValue("30m") Duration resetTokenTtl
) {
    /** 빈 발신 이름·주소와 만료를 기본값으로 맞춘다. */
    public MailProperties {
        if (from == null) {
            from = "";
        }
        if (fromName == null || fromName.isBlank()) {
            fromName = "Groupware";
        }
        if (resetTokenTtl == null || resetTokenTtl.isZero() || resetTokenTtl.isNegative()) {
            resetTokenTtl = Duration.ofMinutes(30);
        }
    }
}

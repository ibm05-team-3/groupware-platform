package com.goodlifecoder.groupware.security.mail;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 메일이 꺼져 있으면 초대 메일을 보내지 않는다. 링크는 로그에 남기지 않는다.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.mail", name = "enabled", havingValue = "false", matchIfMissing = true)
public class LoggingInvitationMailSender implements InvitationMailSender {

    /** 발송하지 않고 수신 주소만 로그에 남긴다. */
    @Override
    public void send(String to, String inviteUrl) {
        log.info("[메일 미발송: app.mail.enabled=false] to={}", to);
    }
}

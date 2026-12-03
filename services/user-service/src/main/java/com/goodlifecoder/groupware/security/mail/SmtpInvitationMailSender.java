package com.goodlifecoder.groupware.security.mail;

import com.goodlifecoder.groupware.common.config.MailProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * Gmail SMTP 로 초대 수락 링크만 보낸다.
 */
@Component
@ConditionalOnProperty(prefix = "app.mail", name = "enabled", havingValue = "true")
public class SmtpInvitationMailSender implements InvitationMailSender {

    private final JavaMailSender mailSender;
    private final MailProperties mailProperties;

    /** 보내는 주소가 없으면 기동을 멈춘다. */
    public SmtpInvitationMailSender(JavaMailSender mailSender, MailProperties mailProperties) {
        if (mailProperties.from() == null || mailProperties.from().isBlank()) {
            throw new IllegalStateException("app.mail.enabled=true이면 MAIL_USERNAME(보내는 Gmail 주소)이 필요합니다");
        }
        this.mailSender = mailSender;
        this.mailProperties = mailProperties;
    }

    /** HTML 초대 메일을 보낸다. 본문은 수락 링크다. */
    @Override
    public void send(String to, String inviteUrl) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(mailProperties.from(), mailProperties.fromName());
            helper.setTo(to);
            helper.setSubject("Groupware 초대");
            helper.setText(html(inviteUrl), true);
            mailSender.send(message);
        } catch (MessagingException | UnsupportedEncodingException ex) {
            throw new IllegalStateException("초대 메일을 보내지 못했습니다.", ex);
        }
    }

    /** 수락 링크만 담는다. 주소는 이스케이프한다. */
    private static String html(String inviteUrl) {
        String escapedUrl = HtmlUtils.htmlEscape(inviteUrl);
        return """
                <!doctype html>
                <html lang="ko"><body style="margin:0;padding:24px;background:#f4f4f2;font-family:'Apple SD Gothic Neo','Malgun Gothic',sans-serif;color:#222">
                <div style="max-width:560px;margin:0 auto;background:#ffffff;border-radius:8px;padding:32px">
                <h1 style="margin:0 0 16px;font-size:20px">초대</h1>
                <p style="margin:28px 0 0"><a href="%s" style="display:inline-block;padding:12px 22px;background:#2f5d50;color:#ffffff;text-decoration:none;border-radius:6px;font-weight:bold">초대 수락</a></p>
                <p style="margin:16px 0 0;font-size:12px;word-break:break-all">%s</p>
                </div></body></html>
                """.formatted(escapedUrl, escapedUrl);
    }
}

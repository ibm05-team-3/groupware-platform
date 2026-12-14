package com.goodlifecoder.groupware.security.mail;

import com.goodlifecoder.groupware.common.config.MailProperties;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SmtpAccountEmailMailSenderTest {

    @Test
    void sendsTheChangeCodeFromTheConfiguredMailbox() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);
        MailProperties mailProperties = new MailProperties(
                true, "roomlink@gmail.com", "Groupware", Duration.ofMinutes(30));
        SmtpAccountEmailMailSender sender = new SmtpAccountEmailMailSender(mailSender, mailProperties);

        sender.send("person@gmail.com", "raw-code");

        verify(mailSender).send(message);
        assertThat(message.getFrom()[0].toString()).contains("roomlink@gmail.com");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("person@gmail.com");
        assertThat(message.getSubject()).isEqualTo("Groupware 이메일 변경");
        String body = message.getContent().toString();
        assertThat(body).contains("raw-code").contains("10분").contains("이메일 변경");
        assertThat(body).doesNotContain("http://");
    }
}

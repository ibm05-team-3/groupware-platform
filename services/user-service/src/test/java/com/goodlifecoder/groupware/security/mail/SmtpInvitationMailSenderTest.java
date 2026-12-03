package com.goodlifecoder.groupware.security.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.common.config.MailProperties;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;

class SmtpInvitationMailSenderTest {

    @Test
    void sendsTheAcceptLinkOnly() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);
        MailProperties mailProperties = new MailProperties(
                true, "roomlink@gmail.com", "Groupware", "http://localhost:5173", Duration.ofMinutes(30));
        SmtpInvitationMailSender sender = new SmtpInvitationMailSender(mailSender, mailProperties);
        String inviteUrl = "http://localhost:5173/invitations/accept?token=raw-token";

        sender.send("person@example.com", inviteUrl);

        verify(mailSender).send(message);
        assertThat(message.getFrom()[0].toString()).contains("roomlink@gmail.com");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("person@example.com");
        assertThat(message.getSubject()).isEqualTo("Groupware 초대");
        assertThat(message.getContent().toString()).contains(inviteUrl);
        assertThat(message.getContent().toString()).doesNotContain("employee");
    }
}

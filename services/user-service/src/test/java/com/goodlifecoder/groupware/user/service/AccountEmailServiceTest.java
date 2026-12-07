package com.goodlifecoder.groupware.user.service;

import com.goodlifecoder.groupware.common.config.MailProperties;
import com.goodlifecoder.groupware.security.dao.PendingSignupStore;
import com.goodlifecoder.groupware.security.dao.PendingSignupStore.PendingSignup;
import com.goodlifecoder.groupware.security.dao.SignupEmailCodeStore;
import com.goodlifecoder.groupware.security.dao.SignupEmailCodeStore.Flow;
import com.goodlifecoder.groupware.security.dao.SignupEmailCodeStore.Status;
import com.goodlifecoder.groupware.security.mail.AccountEmailMailSender;
import com.goodlifecoder.groupware.security.service.AccountEmailRateLimiter;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import com.goodlifecoder.groupware.user.service.AccountEmailService.EmailAlreadyUsedException;
import com.goodlifecoder.groupware.user.service.AccountEmailService.InvalidCodeException;
import com.goodlifecoder.groupware.user.service.AccountEmailService.InvalidEmailException;
import com.goodlifecoder.groupware.user.service.AccountEmailService.MailDisabledException;
import com.goodlifecoder.groupware.user.service.AccountEmailService.MailSendException;
import com.goodlifecoder.groupware.user.service.AccountEmailService.SameEmailException;
import com.goodlifecoder.groupware.user.service.AccountEmailService.TooManyAttemptsException;
import com.goodlifecoder.groupware.user.service.AccountEmailService.TooManyRequestsException;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AccountEmailServiceTest {

    private static final String IP = "203.0.113.5";
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000008");
    private static final String NEXT = "next@test.com";

    private final UserRepository users = mock(UserRepository.class);
    private final SignupEmailCodeStore codes = mock(SignupEmailCodeStore.class);
    private final AccountEmailMailSender mail = mock(AccountEmailMailSender.class);
    private final AccountEmailRateLimiter limits = mock(AccountEmailRateLimiter.class);
    private final PendingSignupStore pending = mock(PendingSignupStore.class);

    @Test
    void currentEmailIsNullWhenMissing() {
        UserEntity user = account(null);

        assertThat(service(true).currentEmail(user)).isNull();
    }

    @Test
    void mailDisabledDoesNotSend() {
        AccountEmailService service = service(false);
        when(pending.find(NEXT)).thenReturn(Optional.empty());
        when(users.findByEmail(NEXT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.sendCode(account("old@test.com"), NEXT, IP))
                .isInstanceOf(MailDisabledException.class);
        verifyNoInteractions(codes, mail, limits);
    }

    @Test
    void blankEmailIsRejected() {
        assertThatThrownBy(() -> service(true).sendCode(account(null), " ", IP))
                .isInstanceOf(InvalidEmailException.class);
        verifyNoInteractions(codes, mail, limits);
    }

    @Test
    void sameEmailIsRejected() {
        assertThatThrownBy(() -> service(true).sendCode(account("Old@Test.com"), " old@test.com ", IP))
                .isInstanceOf(SameEmailException.class);
        verifyNoInteractions(codes, mail);
    }

    @Test
    void takenEmailIsRejected() {
        when(pending.find(NEXT)).thenReturn(Optional.empty());
        UserEntity other = UserEntity.builder().id(UUID.randomUUID()).email(NEXT).build();
        when(users.findByEmail(NEXT)).thenReturn(Optional.of(other));

        assertThatThrownBy(() -> service(true).sendCode(account("old@test.com"), NEXT, IP))
                .isInstanceOf(EmailAlreadyUsedException.class);
        verifyNoInteractions(codes, mail);
    }

    @Test
    void pendingSignupIsRejected() {
        when(pending.find(NEXT)).thenReturn(Optional.of(new PendingSignup(NEXT, "{noop}hash")));

        assertThatThrownBy(() -> service(true).sendCode(account("old@test.com"), NEXT, IP))
                .isInstanceOf(EmailAlreadyUsedException.class);
        verifyNoInteractions(codes, mail, users);
    }

    @Test
    void cooldownDoesNotSend() {
        when(pending.find(NEXT)).thenReturn(Optional.empty());
        when(users.findByEmail(NEXT)).thenReturn(Optional.empty());
        when(codes.coolingDown(Flow.ACCOUNT, NEXT)).thenReturn(true);

        assertThatThrownBy(() -> service(true).sendCode(account("old@test.com"), NEXT, IP))
                .isInstanceOf(TooManyRequestsException.class);
        verifyNoInteractions(limits, mail);
    }

    @Test
    void sendStoresTheCodeOnlyAfterTheMailGoesOut() {
        AccountEmailService service = service(true);
        readyToSend();
        when(codes.issue(Flow.ACCOUNT, NEXT)).thenReturn("raw-code");

        service.sendCode(account("old@test.com"), " Next@test.com ", IP);

        verify(mail).send(NEXT, "raw-code");
        verify(codes).rememberSend(Flow.ACCOUNT, NEXT);
    }

    @Test
    void sendFailureRevokesTheCode() {
        readyToSend();
        when(codes.issue(Flow.ACCOUNT, NEXT)).thenReturn("raw-code");
        doThrow(new IllegalStateException("smtp")).when(mail).send(NEXT, "raw-code");

        assertThatThrownBy(() -> service(true).sendCode(account("old@test.com"), NEXT, IP))
                .isInstanceOf(MailSendException.class);
        verify(codes).revoke(Flow.ACCOUNT, NEXT);
        verify(codes, never()).rememberSend(Flow.ACCOUNT, NEXT);
    }

    @Test
    void confirmChangesTheEmail() {
        UserEntity user = account("old@test.com");
        when(pending.find(NEXT)).thenReturn(Optional.empty());
        when(users.findByEmail(NEXT)).thenReturn(Optional.empty());
        when(codes.check(Flow.ACCOUNT, NEXT, "raw-code")).thenReturn(Status.MATCH);

        service(true).confirm(user, NEXT, " raw-code ");

        assertThat(user.getEmail()).isEqualTo(NEXT);
        verify(users).saveAndFlush(user);
    }

    @Test
    void confirmRejectsAWrongCode() {
        when(pending.find(NEXT)).thenReturn(Optional.empty());
        when(users.findByEmail(NEXT)).thenReturn(Optional.empty());
        when(codes.check(Flow.ACCOUNT, NEXT, "nope")).thenReturn(Status.WRONG);

        assertThatThrownBy(() -> service(true).confirm(account("old@test.com"), NEXT, "nope"))
                .isInstanceOf(InvalidCodeException.class);
        verify(users, never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void confirmRejectsTooManyAttempts() {
        when(pending.find(NEXT)).thenReturn(Optional.empty());
        when(users.findByEmail(NEXT)).thenReturn(Optional.empty());
        when(codes.check(Flow.ACCOUNT, NEXT, "nope")).thenReturn(Status.EXHAUSTED);

        assertThatThrownBy(() -> service(true).confirm(account("old@test.com"), NEXT, "nope"))
                .isInstanceOf(TooManyAttemptsException.class);
        verify(users, never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void confirmTurnsADuplicateRowIntoEmailTaken() {
        UserEntity user = account("old@test.com");
        when(pending.find(NEXT)).thenReturn(Optional.empty());
        when(users.findByEmail(NEXT)).thenReturn(Optional.empty());
        when(codes.check(Flow.ACCOUNT, NEXT, "raw-code")).thenReturn(Status.MATCH);
        when(users.saveAndFlush(user)).thenThrow(new DataIntegrityViolationException("email"));

        assertThatThrownBy(() -> service(true).confirm(user, NEXT, "raw-code"))
                .isInstanceOf(EmailAlreadyUsedException.class);
    }

    private void readyToSend() {
        when(pending.find(NEXT)).thenReturn(Optional.empty());
        when(users.findByEmail(NEXT)).thenReturn(Optional.empty());
        when(codes.coolingDown(Flow.ACCOUNT, NEXT)).thenReturn(false);
        when(limits.allow(NEXT, IP)).thenReturn(true);
    }

    private AccountEmailService service(boolean enabled) {
        MailProperties mailProperties = new MailProperties(
                enabled, "roomlink@gmail.com", "Groupware", Duration.ofMinutes(30));
        return new AccountEmailService(users, mailProperties, codes, mail, limits, pending);
    }

    private static UserEntity account(String email) {
        return UserEntity.builder()
                .id(USER_ID)
                .email(email)
                .enabled(true)
                .build();
    }
}

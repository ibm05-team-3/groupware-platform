package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.dao.RefreshTokenDAO;
import com.goodlifecoder.groupware.security.service.AuthService;
import com.goodlifecoder.groupware.security.service.SignupAccountWriter;
import com.goodlifecoder.groupware.security.service.SignupService.EmailAlreadyUsedException;
import com.goodlifecoder.groupware.tenant.entity.InvitationEntity;
import com.goodlifecoder.groupware.tenant.repository.InvitationRepository;
import com.goodlifecoder.groupware.tenant.service.InvitationSignupService.AccountSession;
import com.goodlifecoder.groupware.tenant.service.InvitationSignupService.InvalidInvitationTokenException;
import com.goodlifecoder.groupware.tenant.service.InvitationSignupService.InvalidSignupException;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class InvitationSignupServiceTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Mock
    private InvitationRepository invitations;
    @Mock
    private UserRepository users;
    @Mock
    private SignupAccountWriter accounts;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthService authService;
    @InjectMocks
    private InvitationSignupService service;

    @Test
    void showsTheInvitationEmailWithoutCreatingAnAccount() {
        when(invitations.findByTokenHash(RefreshTokenDAO.hash("raw-token"))).thenReturn(Optional.of(invite()));

        assertThat(service.email(" raw-token ")).isEqualTo("person@example.com");

        verify(accounts, never()).create(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(authService, never()).openSession(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(invitations, never()).delete(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void createsTheAccountFromTheInvitationEmailAndOpensAnAccountSession() {
        when(invitations.findByTokenHash(RefreshTokenDAO.hash("raw-token"))).thenReturn(Optional.of(invite()));
        when(passwordEncoder.encode("secret")).thenReturn("hash");
        when(users.findByEmail("person@example.com")).thenReturn(Optional.of(UserEntity.builder()
                .id(USER_ID)
                .email("person@example.com")
                .build()));
        when(authService.openSession(USER_ID.toString(), "old-session")).thenReturn("new-session");

        AccountSession session = service.signup("raw-token", "secret", "old-session");

        assertThat(session.sessionId()).isEqualTo("new-session");
        assertThat(session.userId()).isEqualTo(USER_ID.toString());
        verify(accounts).create("person@example.com", "hash");
        verify(invitations, never()).delete(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsABlankPasswordBeforeCreatingAnAccount() {
        assertThatThrownBy(() -> service.signup("raw-token", " ", null))
                .isInstanceOf(InvalidSignupException.class);

        verify(accounts, never()).create(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(invitations, never()).findByTokenHash(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsAnUnknownToken() {
        when(invitations.findByTokenHash(RefreshTokenDAO.hash("missing"))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.signup("missing", "secret", null))
                .isInstanceOf(InvalidInvitationTokenException.class);

        verify(accounts, never()).create(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void leavesTheInviteWhenTheEmailAlreadyHasAnAccount() {
        when(invitations.findByTokenHash(RefreshTokenDAO.hash("raw-token"))).thenReturn(Optional.of(invite()));
        when(passwordEncoder.encode("secret")).thenReturn("hash");
        org.mockito.Mockito.doThrow(new EmailAlreadyUsedException()).when(accounts).create("person@example.com", "hash");

        assertThatThrownBy(() -> service.signup("raw-token", "secret", null))
                .isInstanceOf(EmailAlreadyUsedException.class);

        verify(authService, never()).openSession(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(invitations, never()).delete(org.mockito.ArgumentMatchers.any());
    }

    private static InvitationEntity invite() {
        return InvitationEntity.builder().email(" Person@Example.com ").build();
    }
}

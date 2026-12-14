package com.goodlifecoder.groupware.security.service;

import com.goodlifecoder.groupware.security.config.AuthProperties;
import com.goodlifecoder.groupware.security.dao.BrowserSessionDAO;
import com.goodlifecoder.groupware.security.dao.RefreshTokenDAO;
import com.goodlifecoder.groupware.security.jwt.AccessTokenProvider;
import com.goodlifecoder.groupware.security.session.BrowserSession;
import com.goodlifecoder.groupware.security.session.LoginEntrance;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceRevokeTest {

    private final RefreshTokenDAO refreshTokenDAO = mock(RefreshTokenDAO.class);
    private final BrowserSessionDAO browserSessionDAO = mock(BrowserSessionDAO.class);
    private final AuthService authService = new AuthService(
            mock(AccessTokenProvider.class),
            refreshTokenDAO,
            browserSessionDAO,
            mock(CustomUserDetailsService.class),
            mock(LoginTokenService.class),
            new AuthProperties(
                    null, null, null, null, Duration.ofMinutes(15), Duration.ofDays(7), Duration.ofSeconds(15)
            )
    );

    @Test
    void revokeUserClosesIndexedSessionsAndTheCurrentSession() {
        when(browserSessionDAO.sessionIds("7")).thenReturn(Set.of("other-device"));
        when(browserSessionDAO.find("other-device")).thenReturn(Optional.of(session("refresh-other")));
        when(browserSessionDAO.find("current")).thenReturn(Optional.of(session("refresh-current")));

        authService.revokeUser("7", "current");

        verify(refreshTokenDAO).deleteTokenHash("refresh-other");
        verify(refreshTokenDAO).deleteTokenHash("refresh-current");
        verify(browserSessionDAO).delete("other-device");
        verify(browserSessionDAO).delete("current");
        verify(browserSessionDAO).clearSessionIndex("7");
    }

    @Test
    void revokeTenantClosesOnlyThatTenantSession() {
        UUID tenantId = UUID.fromString("00000000-0000-0000-0000-000000000010");
        UUID otherTenant = UUID.fromString("00000000-0000-0000-0000-000000000011");
        when(browserSessionDAO.sessionIds("7")).thenReturn(Set.of("tenant", "other-tenant", "account"));
        when(browserSessionDAO.find("tenant")).thenReturn(Optional.of(
                new BrowserSession("7", "refresh-tenant", "access", 1L, LoginEntrance.TENANT, tenantId)));
        when(browserSessionDAO.find("other-tenant")).thenReturn(Optional.of(
                new BrowserSession("7", "refresh-other", "access", 1L, LoginEntrance.TENANT, otherTenant)));
        when(browserSessionDAO.find("account")).thenReturn(Optional.of(
                new BrowserSession("7", "refresh-account", "access", 1L, null, null)));

        authService.revokeTenant("7", tenantId);

        verify(refreshTokenDAO).deleteTokenHash("refresh-tenant");
        verify(browserSessionDAO).delete("tenant");
        verify(browserSessionDAO, never()).delete("other-tenant");
        verify(browserSessionDAO, never()).delete("account");
        verify(browserSessionDAO, never()).clearSessionIndex("7");
    }

    private static BrowserSession session(String refreshToken) {
        return new BrowserSession("7", refreshToken, "access", 1L, null, null);
    }
}

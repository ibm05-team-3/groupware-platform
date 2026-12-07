package com.goodlifecoder.groupware.security.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.dto.PlatformRoleChangeRequest;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser.Principal;
import com.goodlifecoder.groupware.security.service.PlatformRoleService;
import com.goodlifecoder.groupware.security.service.PlatformRoleService.OwnAdminException;
import com.goodlifecoder.groupware.security.session.LoginEntrance;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class PlatformRoleControllerTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID MEMBER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final List<String> PERMISSIONS = List.of("user:assignPlatformRole");

    private final CurrentSessionUser currentSessionUser = org.mockito.Mockito.mock(CurrentSessionUser.class);
    private final PlatformRoleService platformRoleService = org.mockito.Mockito.mock(PlatformRoleService.class);
    private final PlatformRoleController controller = new PlatformRoleController(currentSessionUser, platformRoleService);

    @Test
    void requiresASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.grant(request, MEMBER_ID.toString(), "platform_reader");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(platformRoleService, never()).grant(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void grantsReplacesAndRevokes() {
        MockHttpServletRequest request = signedIn();

        ResponseEntity<?> granted = controller.grant(request, MEMBER_ID.toString(), "platform_reader");
        ResponseEntity<?> replaced = controller.replace(
                request, MEMBER_ID.toString(), "platform_reader", new PlatformRoleChangeRequest("platform_admin"));
        ResponseEntity<?> revoked = controller.revoke(request, MEMBER_ID.toString(), "platform_reader");

        assertThat(granted.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(replaced.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(revoked.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(platformRoleService).grant(CALLER_ID, PERMISSIONS, MEMBER_ID.toString(), "platform_reader");
        verify(platformRoleService).replace(
                CALLER_ID, PERMISSIONS, MEMBER_ID.toString(), "platform_reader", "platform_admin");
        verify(platformRoleService).revoke(CALLER_ID, PERMISSIONS, MEMBER_ID.toString(), "platform_reader");
    }

    @Test
    void mapsOwnAdminToConflict() {
        MockHttpServletRequest request = signedIn();
        org.mockito.Mockito.doThrow(new OwnAdminException())
                .when(platformRoleService)
                .revoke(CALLER_ID, PERMISSIONS, CALLER_ID.toString(), "platform_admin");

        ResponseEntity<?> response = controller.revoke(request, CALLER_ID.toString(), "platform_admin");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "OWN_ADMIN"));
    }

    private MockHttpServletRequest signedIn() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.of(
                new Principal(CALLER_ID, LoginEntrance.PLATFORM, null)));
        when(currentSessionUser.permissions(request)).thenReturn(Optional.of(PERMISSIONS));
        return request;
    }
}

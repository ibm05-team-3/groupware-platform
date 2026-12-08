package com.goodlifecoder.groupware.tenant.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser.Principal;
import com.goodlifecoder.groupware.security.session.LoginEntrance;
import com.goodlifecoder.groupware.tenant.dto.PlatformTenantResponse;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantService;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantService.ForbiddenException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class PlatformTenantControllerTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final List<String> PERMISSIONS = List.of("user:listTenants");

    private final CurrentSessionUser currentSessionUser = mock(CurrentSessionUser.class);
    private final PlatformTenantService platformTenantService = mock(PlatformTenantService.class);
    private final PlatformTenantController controller =
            new PlatformTenantController(currentSessionUser, platformTenantService);

    @Test
    void requiresASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.list(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(platformTenantService, never()).list(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void requiresPermissionsOnTheSession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.of(
                new Principal(CALLER_ID, LoginEntrance.PLATFORM, null)));
        when(currentSessionUser.permissions(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.list(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(platformTenantService, never()).list(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void returnsTheTenants() {
        MockHttpServletRequest request = signedIn();
        List<PlatformTenantResponse> tenants = List.of(
                new PlatformTenantResponse("관리자", "admin", "ACTIVE", null));
        when(platformTenantService.list(PERMISSIONS)).thenReturn(tenants);

        ResponseEntity<?> response = controller.list(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(tenants);
    }

    @Test
    void mapsAMissingPermissionToForbidden() {
        MockHttpServletRequest request = signedIn();
        when(platformTenantService.list(PERMISSIONS)).thenThrow(new ForbiddenException());

        ResponseEntity<?> response = controller.list(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "FORBIDDEN"));
    }

    private MockHttpServletRequest signedIn() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.of(
                new Principal(CALLER_ID, LoginEntrance.PLATFORM, null)));
        when(currentSessionUser.permissions(request)).thenReturn(Optional.of(PERMISSIONS));
        return request;
    }
}

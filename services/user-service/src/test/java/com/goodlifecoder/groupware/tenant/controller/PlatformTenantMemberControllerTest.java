package com.goodlifecoder.groupware.tenant.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser.Principal;
import com.goodlifecoder.groupware.security.session.LoginEntrance;
import com.goodlifecoder.groupware.tenant.dto.PlatformTenantMemberRequest;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.AccountNotFoundException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.AlreadyMemberException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.TenantNotFoundException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.TenantSuspendedException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class PlatformTenantMemberControllerTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final List<String> PERMISSIONS = List.of("user:createTenantMembership");
    private static final PlatformTenantMemberRequest REQUEST = new PlatformTenantMemberRequest("ada@example.com");

    private final CurrentSessionUser currentSessionUser = mock(CurrentSessionUser.class);
    private final PlatformTenantMemberService platformTenantMemberService = mock(PlatformTenantMemberService.class);
    private final PlatformTenantMemberController controller =
            new PlatformTenantMemberController(currentSessionUser, platformTenantMemberService);

    @Test
    void requiresASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.add(request, "hanbit", REQUEST);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(platformTenantMemberService, never()).add(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void addsTheMember() {
        MockHttpServletRequest request = signedIn();

        ResponseEntity<?> response = controller.add(request, "hanbit", REQUEST);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verify(platformTenantMemberService).add(PERMISSIONS, "hanbit", "ada@example.com");
    }

    @Test
    void mapsAMissingPermissionToForbidden() {
        MockHttpServletRequest request = signedIn();
        doThrow(new ForbiddenException()).when(platformTenantMemberService).add(PERMISSIONS, "hanbit", "ada@example.com");

        ResponseEntity<?> response = controller.add(request, "hanbit", REQUEST);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "FORBIDDEN"));
    }

    @Test
    void mapsAMissingTenantToNotFound() {
        MockHttpServletRequest request = signedIn();
        doThrow(new TenantNotFoundException()).when(platformTenantMemberService).add(PERMISSIONS, "hanbit", "ada@example.com");

        ResponseEntity<?> response = controller.add(request, "hanbit", REQUEST);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "TENANT_NOT_FOUND"));
    }

    @Test
    void mapsAMissingAccountToNotFound() {
        MockHttpServletRequest request = signedIn();
        doThrow(new AccountNotFoundException()).when(platformTenantMemberService).add(PERMISSIONS, "hanbit", "ada@example.com");

        ResponseEntity<?> response = controller.add(request, "hanbit", REQUEST);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "ACCOUNT_NOT_FOUND"));
    }

    @Test
    void mapsASuspendedTenantToConflict() {
        MockHttpServletRequest request = signedIn();
        doThrow(new TenantSuspendedException()).when(platformTenantMemberService).add(PERMISSIONS, "narae", "ada@example.com");

        ResponseEntity<?> response = controller.add(request, "narae", REQUEST);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "TENANT_SUSPENDED"));
    }

    @Test
    void mapsAnExistingMemberToConflict() {
        MockHttpServletRequest request = signedIn();
        doThrow(new AlreadyMemberException()).when(platformTenantMemberService).add(PERMISSIONS, "hanbit", "ada@example.com");

        ResponseEntity<?> response = controller.add(request, "hanbit", REQUEST);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "ALREADY_MEMBER"));
    }

    private MockHttpServletRequest signedIn() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.of(
                new Principal(CALLER_ID, LoginEntrance.PLATFORM, null)));
        when(currentSessionUser.permissions(request)).thenReturn(Optional.of(PERMISSIONS));
        return request;
    }
}

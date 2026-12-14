package com.goodlifecoder.groupware.tenant.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser.Principal;
import com.goodlifecoder.groupware.security.http.SessionCookieFactory;
import com.goodlifecoder.groupware.security.service.AuthService;
import com.goodlifecoder.groupware.security.session.LoginEntrance;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService.InvalidRoleException;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService.RootAdminException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class TenantRoleAssignmentControllerTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID MEMBER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final List<String> PERMISSIONS = List.of("user:assignTenantRole");

    private final CurrentSessionUser currentSessionUser = mock(CurrentSessionUser.class);
    private final SessionCookieFactory sessionCookieFactory = mock(SessionCookieFactory.class);
    private final AuthService authService = mock(AuthService.class);
    private final TenantRoleAssignmentService assignmentService = mock(TenantRoleAssignmentService.class);
    private final TenantRoleAssignmentController controller = new TenantRoleAssignmentController(
            currentSessionUser, sessionCookieFactory, authService, assignmentService);

    @Test
    void requiresASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.grant(request, MEMBER_ID.toString(), "hr_drafter");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(assignmentService, never()).grant(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void grantsAndRevokes() {
        MockHttpServletRequest request = signedIn();

        ResponseEntity<?> granted = controller.grant(request, MEMBER_ID.toString(), "hr_drafter");
        ResponseEntity<?> revoked = controller.revoke(request, MEMBER_ID.toString(), "hr_drafter");

        assertThat(granted.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(revoked.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(assignmentService).grant(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "hr_drafter");
        verify(assignmentService).revoke(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "hr_drafter");
        verify(authService, never()).reissueTenantAccess(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void reissuesTheCallerSessionWhenTheirOwnRoleChanges() {
        MockHttpServletRequest request = signedIn();
        when(sessionCookieFactory.read(request)).thenReturn(Optional.of("sid"));
        when(assignmentService.grant(CALLER_ID, TENANT_ID, PERMISSIONS, CALLER_ID.toString(), "hr_drafter"))
                .thenReturn(true);

        ResponseEntity<?> response = controller.grant(request, CALLER_ID.toString(), "hr_drafter");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(authService).reissueTenantAccess("sid", CALLER_ID, TENANT_ID);
    }

    @Test
    void doesNotReissueWhenAnotherMembersRoleChanges() {
        MockHttpServletRequest request = signedIn();
        when(assignmentService.grant(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "hr_drafter"))
                .thenReturn(true);

        controller.grant(request, MEMBER_ID.toString(), "hr_drafter");

        verify(authService, never()).reissueTenantAccess(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void mapsARootAdminRemovalToConflict() {
        MockHttpServletRequest request = signedIn();
        org.mockito.Mockito.doThrow(new RootAdminException())
                .when(assignmentService)
                .revoke(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "tenant_admin");

        ResponseEntity<?> response = controller.revoke(request, MEMBER_ID.toString(), "tenant_admin");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "ROOT_ADMIN"));
    }

    @Test
    void mapsAnUnknownRoleToBadRequest() {
        MockHttpServletRequest request = signedIn();
        org.mockito.Mockito.doThrow(new InvalidRoleException())
                .when(assignmentService)
                .grant(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "invited_member");

        ResponseEntity<?> response = controller.grant(request, MEMBER_ID.toString(), "invited_member");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "INVALID_ROLE"));
    }

    private MockHttpServletRequest signedIn() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.of(
                new Principal(CALLER_ID, LoginEntrance.TENANT, TENANT_ID)));
        when(currentSessionUser.permissions(request)).thenReturn(Optional.of(PERMISSIONS));
        return request;
    }
}

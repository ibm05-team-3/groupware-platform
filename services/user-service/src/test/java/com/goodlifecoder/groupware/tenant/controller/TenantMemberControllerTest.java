package com.goodlifecoder.groupware.tenant.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser.Principal;
import com.goodlifecoder.groupware.security.jwt.AccessTokenProvider;
import com.goodlifecoder.groupware.security.jwt.AccessTokenProvider.VerifiedAccessToken;
import com.goodlifecoder.groupware.security.session.LoginEntrance;
import com.goodlifecoder.groupware.tenant.dto.TenantMemberResponse;
import com.goodlifecoder.groupware.tenant.service.TenantMemberService;
import com.goodlifecoder.groupware.tenant.service.TenantMemberService.ForbiddenException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class TenantMemberControllerTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID MEMBER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final List<String> PERMISSIONS = List.of("user:listTenantMemberships");

    private final CurrentSessionUser currentSessionUser = mock(CurrentSessionUser.class);
    private final TenantMemberService tenantMemberService = mock(TenantMemberService.class);
    private final AccessTokenProvider accessTokenProvider = mock(AccessTokenProvider.class);
    private final TenantMemberController controller = new TenantMemberController(
            currentSessionUser, tenantMemberService, accessTokenProvider);

    @Test
    void requiresASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.list(request, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(tenantMemberService, never()).list(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void returnsTheTenantMembers() {
        MockHttpServletRequest request = signedIn();
        List<TenantMemberResponse> members = List.of(
                new TenantMemberResponse(MEMBER_ID, "person@example.com", false, List.of(), null));
        when(tenantMemberService.list(CALLER_ID, TENANT_ID, PERMISSIONS, null)).thenReturn(members);

        ResponseEntity<?> response = controller.list(request, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(members);
    }

    @Test
    void mapsAMissingPermissionToForbidden() {
        MockHttpServletRequest request = signedIn();
        when(tenantMemberService.list(CALLER_ID, TENANT_ID, PERMISSIONS, null)).thenThrow(new ForbiddenException());

        ResponseEntity<?> response = controller.list(request, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "FORBIDDEN"));
    }

    @Test
    void passesTheRoleCodeToTheService() {
        MockHttpServletRequest request = signedIn();
        when(tenantMemberService.list(CALLER_ID, TENANT_ID, PERMISSIONS, "approval_drafter")).thenReturn(List.of());

        ResponseEntity<?> response = controller.list(request, "approval_drafter");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(List.of());
    }

    @Test
    void acceptsABearerTokenWhenTheSessionIsMissing() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token");
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());
        when(accessTokenProvider.verify("token")).thenReturn(Optional.of(
                new VerifiedAccessToken(CALLER_ID, PERMISSIONS, TENANT_ID)));
        when(tenantMemberService.list(CALLER_ID, TENANT_ID, PERMISSIONS, "approval_drafter")).thenReturn(List.of());

        ResponseEntity<?> response = controller.list(request, "approval_drafter");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(List.of());
    }

    @Test
    void mapsAnInvalidRoleToBadRequest() {
        MockHttpServletRequest request = signedIn();
        when(tenantMemberService.list(CALLER_ID, TENANT_ID, PERMISSIONS, "승인"))
                .thenThrow(new TenantMemberService.InvalidRoleException());

        ResponseEntity<?> response = controller.list(request, "승인");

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

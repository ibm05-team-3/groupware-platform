package com.goodlifecoder.groupware.tenant.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.jwt.AccessTokenProvider;
import com.goodlifecoder.groupware.security.jwt.AccessTokenProvider.VerifiedAccessToken;
import com.goodlifecoder.groupware.tenant.dto.TenantMembershipResponse;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipService;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipService.InvalidUserIdException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipService.MembershipNotFoundException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class TenantMembershipControllerTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final String TOKEN = "access-token";
    private static final List<String> PERMISSIONS = List.of("user:getTenantMembership");

    private final AccessTokenProvider accessTokenProvider = org.mockito.Mockito.mock(AccessTokenProvider.class);
    private final TenantMembershipService tenantMembershipService = org.mockito.Mockito.mock(TenantMembershipService.class);
    private final TenantMembershipController controller =
            new TenantMembershipController(accessTokenProvider, tenantMembershipService);

    @Test
    void requiresABearerToken() {
        ResponseEntity<?> response = controller.membership(new MockHttpServletRequest(), USER_ID.toString());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(tenantMembershipService, never()).find(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void requiresAReadableToken() {
        when(accessTokenProvider.verify(TOKEN)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.membership(authorized(), USER_ID.toString());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(tenantMembershipService, never()).find(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void returnsTheMembership() {
        when(accessTokenProvider.verify(TOKEN)).thenReturn(Optional.of(new VerifiedAccessToken(PERMISSIONS, TENANT_ID)));
        when(tenantMembershipService.find(TENANT_ID, PERMISSIONS, USER_ID.toString()))
                .thenReturn(new TenantMembershipResponse(USER_ID, MembershipStatus.ACTIVE));

        ResponseEntity<?> response = controller.membership(authorized(), USER_ID.toString());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(new TenantMembershipResponse(USER_ID, MembershipStatus.ACTIVE));
    }

    @Test
    void mapsAMissingPermissionToForbidden() {
        when(accessTokenProvider.verify(TOKEN)).thenReturn(Optional.of(new VerifiedAccessToken(PERMISSIONS, null)));
        when(tenantMembershipService.find(null, PERMISSIONS, USER_ID.toString())).thenThrow(new ForbiddenException());

        ResponseEntity<?> response = controller.membership(authorized(), USER_ID.toString());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "FORBIDDEN"));
    }

    @Test
    void mapsABadUserId() {
        when(accessTokenProvider.verify(TOKEN)).thenReturn(Optional.of(new VerifiedAccessToken(PERMISSIONS, TENANT_ID)));
        when(tenantMembershipService.find(TENANT_ID, PERMISSIONS, "nope")).thenThrow(new InvalidUserIdException());

        ResponseEntity<?> response = controller.membership(authorized(), "nope");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "INVALID_USER_ID"));
    }

    @Test
    void mapsAMissingMembership() {
        when(accessTokenProvider.verify(TOKEN)).thenReturn(Optional.of(new VerifiedAccessToken(PERMISSIONS, TENANT_ID)));
        when(tenantMembershipService.find(TENANT_ID, PERMISSIONS, USER_ID.toString()))
                .thenThrow(new MembershipNotFoundException());

        ResponseEntity<?> response = controller.membership(authorized(), USER_ID.toString());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "MEMBERSHIP_NOT_FOUND"));
    }

    private static MockHttpServletRequest authorized() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN);
        return request;
    }
}

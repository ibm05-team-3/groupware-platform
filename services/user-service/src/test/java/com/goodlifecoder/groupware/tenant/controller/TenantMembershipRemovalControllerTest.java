package com.goodlifecoder.groupware.tenant.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser.Principal;
import com.goodlifecoder.groupware.security.http.SessionCookieFactory;
import com.goodlifecoder.groupware.security.session.LoginEntrance;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.InvalidUserIdException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.MembershipNotFoundException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.RootMemberException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class TenantMembershipRemovalControllerTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID TARGET_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final List<String> PERMISSIONS = List.of("user:deleteTenantMembership");

    private final CurrentSessionUser currentSessionUser = mock(CurrentSessionUser.class);
    private final TenantMembershipRemovalService removalService = mock(TenantMembershipRemovalService.class);
    private final SessionCookieFactory sessionCookieFactory = mock(SessionCookieFactory.class);
    private final TenantMembershipRemovalController controller =
            new TenantMembershipRemovalController(currentSessionUser, removalService, sessionCookieFactory);

    @Test
    void requiresASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.remove(request, new MockHttpServletResponse(), TARGET_ID.toString(), null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(removalService, never()).remove(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void removesAnotherMemberWithoutClearingTheCallerCookie() {
        MockHttpServletRequest request = signedIn(CALLER_ID);
        MockHttpServletResponse response = new MockHttpServletResponse();

        ResponseEntity<?> result = controller.remove(request, response, TARGET_ID.toString(), null);

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNull();
        verify(removalService).remove(CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), null, null);
    }

    @Test
    void clearsTheCookieWhenTheCallerRemovesThemself() {
        MockHttpServletRequest request = signedIn(TARGET_ID);
        MockHttpServletResponse response = new MockHttpServletResponse();
        when(sessionCookieFactory.clear()).thenReturn(ResponseCookie.from("SESSION", "").path("/").maxAge(0).build());

        ResponseEntity<?> result = controller.remove(request, response, TARGET_ID.toString(), null);

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
        verify(removalService).remove(TARGET_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), null, null);
    }

    @Test
    void mapsForbiddenInvalidMissingAndRoot() {
        MockHttpServletRequest request = signedIn(CALLER_ID);
        doThrow(new ForbiddenException()).when(removalService)
                .remove(CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), null, null);
        assertThat(controller.remove(request, new MockHttpServletResponse(), TARGET_ID.toString(), null).getBody())
                .isEqualTo(Map.of("code", "FORBIDDEN"));

        doThrow(new InvalidUserIdException()).when(removalService)
                .remove(CALLER_ID, TENANT_ID, PERMISSIONS, "nope", null, null);
        ResponseEntity<?> invalid = controller.remove(request, new MockHttpServletResponse(), "nope", null);
        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(invalid.getBody()).isEqualTo(Map.of("code", "INVALID_USER_ID"));

        doThrow(new MembershipNotFoundException()).when(removalService)
                .remove(CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), null, null);
        ResponseEntity<?> missing = controller.remove(request, new MockHttpServletResponse(), TARGET_ID.toString(), null);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missing.getBody()).isEqualTo(Map.of("code", "MEMBERSHIP_NOT_FOUND"));

        doThrow(new RootMemberException()).when(removalService)
                .remove(CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), null, null);
        ResponseEntity<?> root = controller.remove(request, new MockHttpServletResponse(), TARGET_ID.toString(), null);
        assertThat(root.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(root.getBody()).isEqualTo(Map.of("code", "ROOT_MEMBER"));
    }

    @Test
    void requiresBearerBeforeUnlinkingAnEmployee() {
        MockHttpServletRequest request = signedIn(CALLER_ID);

        ResponseEntity<?> response = controller.remove(request, new MockHttpServletResponse(), TARGET_ID.toString(), 15L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(removalService, never()).remove(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void passesTheEmployeeIdAndAuthorization() {
        MockHttpServletRequest request = signedIn(CALLER_ID);
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer access-token");

        ResponseEntity<?> result = controller.remove(request, new MockHttpServletResponse(), TARGET_ID.toString(), 15L);

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(removalService).remove(
                CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), 15L, "Bearer access-token");
    }

    private MockHttpServletRequest signedIn(UUID userId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.of(
                new Principal(userId, LoginEntrance.TENANT, TENANT_ID)));
        when(currentSessionUser.permissions(request)).thenReturn(Optional.of(PERMISSIONS));
        return request;
    }
}

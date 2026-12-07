package com.goodlifecoder.groupware.security.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.dto.PlatformUserResponse;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser.Principal;
import com.goodlifecoder.groupware.security.service.PlatformUserService;
import com.goodlifecoder.groupware.security.service.PlatformUserService.ForbiddenException;
import com.goodlifecoder.groupware.security.session.LoginEntrance;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class PlatformUserControllerTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final List<String> PERMISSIONS = List.of("user:listMembers");

    private final CurrentSessionUser currentSessionUser = mock(CurrentSessionUser.class);
    private final PlatformUserService platformUserService = mock(PlatformUserService.class);
    private final PlatformUserController controller = new PlatformUserController(currentSessionUser, platformUserService);

    @Test
    void requiresASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.list(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(platformUserService, never()).list(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void requiresPermissionsOnTheSession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.of(
                new Principal(CALLER_ID, LoginEntrance.PLATFORM, null)));
        when(currentSessionUser.permissions(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.list(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(platformUserService, never()).list(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void returnsTheUsers() {
        MockHttpServletRequest request = signedIn();
        List<PlatformUserResponse> users = List.of(
                new PlatformUserResponse(USER_ID, "person@example.com", true, null));
        when(platformUserService.list(PERMISSIONS)).thenReturn(users);

        ResponseEntity<?> response = controller.list(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(users);
    }

    @Test
    void mapsAMissingPermissionToForbidden() {
        MockHttpServletRequest request = signedIn();
        when(platformUserService.list(PERMISSIONS)).thenThrow(new ForbiddenException());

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

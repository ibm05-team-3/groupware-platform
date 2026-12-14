package com.goodlifecoder.groupware.security.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.dto.SessionPermissionsResponse;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.SessionCookieFactory;
import com.goodlifecoder.groupware.security.service.AuthService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class AuthControllerPermissionsTest {

    private final CurrentSessionUser currentSessionUser = mock(CurrentSessionUser.class);
    private final AuthController controller = new AuthController(
            mock(AuthService.class),
            mock(SessionCookieFactory.class),
            currentSessionUser);

    @Test
    void returnsTheSessionPermissions() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.permissions(request)).thenReturn(Optional.of(List.of("user:assignTenantRole")));

        ResponseEntity<SessionPermissionsResponse> response = controller.permissions(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(new SessionPermissionsResponse(List.of("user:assignTenantRole")));
    }

    @Test
    void rejectsAnUnreadableToken() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.permissions(request)).thenReturn(Optional.empty());

        ResponseEntity<SessionPermissionsResponse> response = controller.permissions(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).isNull();
    }
}

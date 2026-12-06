package com.goodlifecoder.groupware.tenant.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser.Principal;
import com.goodlifecoder.groupware.security.session.LoginEntrance;
import com.goodlifecoder.groupware.tenant.dto.InvitedEmployeeUserIdRequest;
import com.goodlifecoder.groupware.tenant.service.InvitedEmployeeService;
import com.goodlifecoder.groupware.tenant.service.InvitedEmployeeService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.InvitedEmployeeService.InvalidUserIdException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class InvitedEmployeeControllerTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final String ACCOUNT_ID = "00000000-0000-0000-0000-0000000000bb";
    private static final String AUTHORIZATION = "Bearer access-token";
    private static final List<String> PERMISSIONS = List.of("user:registerInvitedEmployee");

    private final CurrentSessionUser currentSessionUser = mock(CurrentSessionUser.class);
    private final InvitedEmployeeService invitedEmployeeService = mock(InvitedEmployeeService.class);
    private final InvitedEmployeeController controller =
            new InvitedEmployeeController(currentSessionUser, invitedEmployeeService);

    @Test
    void requiresASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.register(request, 15L, new InvitedEmployeeUserIdRequest(ACCOUNT_ID));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(invitedEmployeeService, never()).register(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void requiresAReadableToken() {
        MockHttpServletRequest request = signedIn();
        when(currentSessionUser.permissions(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.register(request, 15L, new InvitedEmployeeUserIdRequest(ACCOUNT_ID));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(invitedEmployeeService, never()).register(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void requiresABearerToken() {
        MockHttpServletRequest request = signedIn();
        request.removeHeader(HttpHeaders.AUTHORIZATION);

        ResponseEntity<?> response = controller.register(request, 15L, new InvitedEmployeeUserIdRequest(ACCOUNT_ID));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(invitedEmployeeService, never()).register(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void mapsAMissingPermissionToForbidden() {
        when(invitedEmployeeService.register(TENANT_ID, PERMISSIONS, 15L, ACCOUNT_ID, AUTHORIZATION))
                .thenThrow(new ForbiddenException());

        ResponseEntity<?> response = controller.register(signedIn(), 15L, new InvitedEmployeeUserIdRequest(ACCOUNT_ID));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "FORBIDDEN"));
    }

    @Test
    void mapsABadUserId() {
        when(invitedEmployeeService.register(TENANT_ID, PERMISSIONS, 15L, "nope", AUTHORIZATION))
                .thenThrow(new InvalidUserIdException());

        ResponseEntity<?> response = controller.register(signedIn(), 15L, new InvitedEmployeeUserIdRequest("nope"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "INVALID_USER_ID"));
    }

    @Test
    void returnsTheHrStatusAndBody() {
        byte[] hrBody = "{\"id\":15}".getBytes(StandardCharsets.UTF_8);
        ResponseEntity<?> hrResponse = ResponseEntity.status(HttpStatus.CONFLICT).body(hrBody);
        doReturn(hrResponse).when(invitedEmployeeService)
                .register(TENANT_ID, PERMISSIONS, 15L, ACCOUNT_ID, AUTHORIZATION);

        ResponseEntity<?> response = controller.register(signedIn(), 15L, new InvitedEmployeeUserIdRequest(ACCOUNT_ID));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isEqualTo(hrBody);
    }

    @Test
    void passesTheReceivedAuthorization() {
        ResponseEntity<?> hrResponse = ResponseEntity.ok().body(new byte[0]);
        doReturn(hrResponse).when(invitedEmployeeService)
                .register(TENANT_ID, PERMISSIONS, 15L, ACCOUNT_ID, AUTHORIZATION);

        controller.register(signedIn(), 15L, new InvitedEmployeeUserIdRequest(ACCOUNT_ID));

        verify(invitedEmployeeService).register(TENANT_ID, PERMISSIONS, 15L, ACCOUNT_ID, AUTHORIZATION);
    }

    private MockHttpServletRequest signedIn() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, AUTHORIZATION);
        when(currentSessionUser.principal(request))
                .thenReturn(Optional.of(new Principal(USER_ID, LoginEntrance.TENANT, TENANT_ID)));
        when(currentSessionUser.permissions(request)).thenReturn(Optional.of(PERMISSIONS));
        return request;
    }
}

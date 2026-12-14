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
import com.goodlifecoder.groupware.tenant.service.EmployeeListService;
import com.goodlifecoder.groupware.tenant.service.EmployeeListService.ForbiddenException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class EmployeeListControllerTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final List<String> PERMISSIONS = List.of("user:listEmployees");

    private final CurrentSessionUser currentSessionUser = mock(CurrentSessionUser.class);
    private final EmployeeListService employeeListService = mock(EmployeeListService.class);
    private final AccessTokenProvider accessTokenProvider = mock(AccessTokenProvider.class);
    private final EmployeeListController controller = new EmployeeListController(
            currentSessionUser, employeeListService, accessTokenProvider);

    @Test
    void requiresABearerSession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.of(
                new Principal(CALLER_ID, LoginEntrance.TENANT, TENANT_ID)));
        when(currentSessionUser.permissions(request)).thenReturn(Optional.of(PERMISSIONS));

        ResponseEntity<?> response = controller.list(request, 0);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(employeeListService, never()).list(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void acceptsABearerTokenWhenTheSessionIsMissing() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token");
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());
        when(accessTokenProvider.verify("token")).thenReturn(Optional.of(
                new VerifiedAccessToken(CALLER_ID, PERMISSIONS, TENANT_ID)));
        byte[] body = "{\"content\":[]}".getBytes(StandardCharsets.UTF_8);
        when(employeeListService.list(CALLER_ID, TENANT_ID, PERMISSIONS, "Bearer token", 0))
                .thenReturn(ResponseEntity.ok(body));

        ResponseEntity<?> response = controller.list(request, 0);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(body);
    }

    @Test
    void returnsTheEmployeePage() {
        MockHttpServletRequest request = signedIn();
        byte[] body = "{\"content\":[],\"page\":0,\"size\":200,\"totalElements\":0,\"totalPages\":0}".getBytes(StandardCharsets.UTF_8);
        when(employeeListService.list(CALLER_ID, TENANT_ID, PERMISSIONS, "Bearer access-token", 2))
                .thenReturn(ResponseEntity.ok(body));

        ResponseEntity<?> response = controller.list(request, 2);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(body);
    }

    @Test
    void mapsAMissingPermissionToForbidden() {
        MockHttpServletRequest request = signedIn();
        when(employeeListService.list(CALLER_ID, TENANT_ID, PERMISSIONS, "Bearer access-token", 0))
                .thenThrow(new ForbiddenException());

        ResponseEntity<?> response = controller.list(request, 0);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "FORBIDDEN"));
    }

    private MockHttpServletRequest signedIn() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer access-token");
        when(currentSessionUser.principal(request)).thenReturn(Optional.of(
                new Principal(CALLER_ID, LoginEntrance.TENANT, TENANT_ID)));
        when(currentSessionUser.permissions(request)).thenReturn(Optional.of(PERMISSIONS));
        return request;
    }
}

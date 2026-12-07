package com.goodlifecoder.groupware.tenant.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser.Principal;
import com.goodlifecoder.groupware.security.session.LoginEntrance;
import com.goodlifecoder.groupware.tenant.dto.InvitedEmployeeUserIdRequest;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.HrRejectedException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class EmployeeAssignmentControllerTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final String ACCOUNT_ID = "00000000-0000-0000-0000-0000000000bb";
    private static final List<String> PERMISSIONS = List.of("hr:updateEmployeeUserId");

    private final CurrentSessionUser currentSessionUser = mock(CurrentSessionUser.class);
    private final EmployeeAssignmentService employeeAssignmentService = mock(EmployeeAssignmentService.class);
    private final EmployeeAssignmentController controller =
            new EmployeeAssignmentController(currentSessionUser, employeeAssignmentService);

    @Test
    void requiresABearerSession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.of(
                new Principal(CALLER_ID, LoginEntrance.TENANT, TENANT_ID)));
        when(currentSessionUser.permissions(request)).thenReturn(Optional.of(PERMISSIONS));

        ResponseEntity<?> response = controller.assign(request, 15L, new InvitedEmployeeUserIdRequest(ACCOUNT_ID));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(employeeAssignmentService, never()).assign(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void returnsTheHrBody() {
        MockHttpServletRequest request = signedIn();
        byte[] body = "{\"id\":15}".getBytes(StandardCharsets.UTF_8);
        when(employeeAssignmentService.assign(CALLER_ID, TENANT_ID, PERMISSIONS, 15L, ACCOUNT_ID, "Bearer access-token"))
                .thenReturn(ResponseEntity.ok(body));

        ResponseEntity<?> response = controller.assign(request, 15L, new InvitedEmployeeUserIdRequest(ACCOUNT_ID));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(body);
    }

    @Test
    void mapsAMissingPermissionToForbidden() {
        MockHttpServletRequest request = signedIn();
        when(employeeAssignmentService.assign(CALLER_ID, TENANT_ID, PERMISSIONS, 15L, ACCOUNT_ID, "Bearer access-token"))
                .thenThrow(new ForbiddenException());

        ResponseEntity<?> response = controller.assign(request, 15L, new InvitedEmployeeUserIdRequest(ACCOUNT_ID));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "FORBIDDEN"));
    }

    @Test
    void returnsTheHrStatusWhenTheLinkIsRefused() {
        MockHttpServletRequest request = signedIn();
        byte[] body = "{\"detail\":\"이미 다른 직원에 연결된 계정입니다.\"}".getBytes(StandardCharsets.UTF_8);
        when(employeeAssignmentService.unassign(CALLER_ID, TENANT_ID, PERMISSIONS, 15L, "Bearer access-token"))
                .thenThrow(new HrRejectedException(ResponseEntity.status(HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(body)));

        ResponseEntity<?> response = controller.unassign(request, 15L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isEqualTo(body);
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

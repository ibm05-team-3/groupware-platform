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
import com.goodlifecoder.groupware.tenant.dto.InvitationAcceptRequest;
import com.goodlifecoder.groupware.tenant.dto.InvitationCreateRequest;
import com.goodlifecoder.groupware.tenant.dto.InvitationResponse;
import com.goodlifecoder.groupware.tenant.dto.PendingInvitationResponse;
import com.goodlifecoder.groupware.tenant.dto.TenantResponse;
import com.goodlifecoder.groupware.tenant.service.InvitationService;
import com.goodlifecoder.groupware.tenant.service.InvitationService.AlreadyMemberException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.EmailMismatchException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InactiveTenantException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvalidInvitationTokenException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvitationMailException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvitationNotFoundException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvalidInvitationException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.MailDisabledException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.MissingAccountException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvitationForbiddenException;
import com.goodlifecoder.groupware.tenant.service.InvitedEmployeeService.EmployeeLinkException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class InvitationControllerTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID INVITE_ID = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final List<String> PERMISSIONS = List.of("user:createInvitation");

    private final CurrentSessionUser currentSessionUser = mock(CurrentSessionUser.class);
    private final InvitationService invitationService = mock(InvitationService.class);
    private final InvitationController controller = new InvitationController(currentSessionUser, invitationService);

    @Test
    void requiresASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.create(request, new InvitationCreateRequest("person@example.com", null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(invitationService, never()).invite(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void createsAnInviteForTheSessionTenant() {
        HttpServletRequest request = signedIn();
        when(invitationService.invite(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com", 15L))
                .thenReturn(new InvitationResponse(INVITE_ID, "person@example.com", 15L));

        ResponseEntity<?> response = controller.create(request, new InvitationCreateRequest("person@example.com", 15L));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isEqualTo(new InvitationResponse(INVITE_ID, "person@example.com", 15L));
    }

    @Test
    void rejectsAMissingBody() {
        ResponseEntity<?> response = controller.create(signedIn(), null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "INVALID_REQUEST"));
    }

    @Test
    void mapsRootMembershipFailureToForbidden() {
        when(invitationService.invite(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com", null))
                .thenThrow(new InvitationForbiddenException());

        ResponseEntity<?> response = controller.create(signedIn(), new InvitationCreateRequest("person@example.com", null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "FORBIDDEN"));
    }

    @Test
    void mapsABadEmailToInvalidRequest() {
        when(invitationService.invite(USER_ID, TENANT_ID, PERMISSIONS, "nope", null)).thenThrow(new InvalidInvitationException());

        ResponseEntity<?> response = controller.create(signedIn(), new InvitationCreateRequest("nope", null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "INVALID_REQUEST"));
    }

    @Test
    void mapsDisabledMailToServiceUnavailable() {
        when(invitationService.invite(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com", null))
                .thenThrow(new MailDisabledException());

        ResponseEntity<?> response = controller.create(signedIn(), new InvitationCreateRequest("person@example.com", null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "MAIL_DISABLED"));
    }

    @Test
    void mapsAFailedSendToServiceUnavailable() {
        when(invitationService.invite(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com", null))
                .thenThrow(new InvitationMailException());

        ResponseEntity<?> response = controller.create(signedIn(), new InvitationCreateRequest("person@example.com", null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "MAIL_SEND_FAILED"));
    }

    @Test
    void acceptRequiresASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.accept(request, new InvitationAcceptRequest("raw-token"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(invitationService, never()).accept(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void acceptReturnsTheJoinedTenant() {
        when(invitationService.accept(USER_ID, "raw-token")).thenReturn(new TenantResponse("아크미", "acme"));

        ResponseEntity<?> response = controller.accept(signedIn(), new InvitationAcceptRequest("raw-token"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(new TenantResponse("아크미", "acme"));
    }

    @Test
    void acceptRejectsAMissingBody() {
        ResponseEntity<?> response = controller.accept(signedIn(), null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "INVALID_REQUEST"));
    }

    @Test
    void acceptMapsAnUnknownToken() {
        when(invitationService.accept(USER_ID, "raw-token")).thenThrow(new InvalidInvitationTokenException());

        ResponseEntity<?> response = controller.accept(signedIn(), new InvitationAcceptRequest("raw-token"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "INVALID_TOKEN"));
    }

    @Test
    void acceptMapsADifferentEmailToForbidden() {
        when(invitationService.accept(USER_ID, "raw-token")).thenThrow(new EmailMismatchException());

        ResponseEntity<?> response = controller.accept(signedIn(), new InvitationAcceptRequest("raw-token"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "EMAIL_MISMATCH"));
    }

    @Test
    void acceptMapsAnExistingMembershipToConflict() {
        when(invitationService.accept(USER_ID, "raw-token")).thenThrow(new AlreadyMemberException());

        ResponseEntity<?> response = controller.accept(signedIn(), new InvitationAcceptRequest("raw-token"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "ALREADY_MEMBER"));
    }

    @Test
    void acceptMapsASuspendedTenant() {
        when(invitationService.accept(USER_ID, "raw-token")).thenThrow(new InactiveTenantException());

        ResponseEntity<?> response = controller.accept(signedIn(), new InvitationAcceptRequest("raw-token"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "TENANT_SUSPENDED"));
    }

    @Test
    void acceptMapsAnEmployeeLinkFailure() {
        when(invitationService.accept(USER_ID, "raw-token"))
                .thenThrow(new EmployeeLinkException("EMPLOYEE_LINK_FAILED"));

        ResponseEntity<?> response = controller.accept(signedIn(), new InvitationAcceptRequest("raw-token"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "EMPLOYEE_LINK_FAILED"));
    }

    @Test
    void acceptMapsAMissingAccountToUnauthorized() {
        when(invitationService.accept(USER_ID, "raw-token")).thenThrow(new MissingAccountException());

        ResponseEntity<?> response = controller.accept(signedIn(), new InvitationAcceptRequest("raw-token"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).isNull();
    }

    @Test
    void listsPendingInvites() {
        HttpServletRequest request = signedInWith(List.of("user:listInvitations"));
        List<PendingInvitationResponse> invites = List.of(new PendingInvitationResponse("person@example.com", 15L));
        when(invitationService.list(USER_ID, TENANT_ID, List.of("user:listInvitations"))).thenReturn(invites);

        ResponseEntity<?> response = controller.list(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(invites);
    }

    @Test
    void mapsAMissingListPermissionToForbidden() {
        HttpServletRequest request = signedInWith(List.of("user:listInvitations"));
        when(invitationService.list(USER_ID, TENANT_ID, List.of("user:listInvitations")))
                .thenThrow(new InvitationForbiddenException());

        ResponseEntity<?> response = controller.list(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "FORBIDDEN"));
    }

    @Test
    void cancelsByEmail() {
        HttpServletRequest request = signedInWith(List.of("user:deleteInvitation"));

        ResponseEntity<?> response = controller.cancel(request, "person@example.com");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(invitationService).cancel(USER_ID, TENANT_ID, List.of("user:deleteInvitation"), "person@example.com");
    }

    @Test
    void mapsAMissingInviteToNotFound() {
        HttpServletRequest request = signedInWith(List.of("user:deleteInvitation"));
        doThrow(new InvitationNotFoundException())
                .when(invitationService)
                .cancel(USER_ID, TENANT_ID, List.of("user:deleteInvitation"), "person@example.com");

        ResponseEntity<?> response = controller.cancel(request, "person@example.com");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "INVITATION_NOT_FOUND"));
    }

    @Test
    void mapsABadCancelEmailToInvalidRequest() {
        HttpServletRequest request = signedInWith(List.of("user:deleteInvitation"));
        doThrow(new InvalidInvitationException())
                .when(invitationService)
                .cancel(USER_ID, TENANT_ID, List.of("user:deleteInvitation"), "nope");

        ResponseEntity<?> response = controller.cancel(request, "nope");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "INVALID_REQUEST"));
    }

    private HttpServletRequest signedIn() {
        return signedInWith(PERMISSIONS);
    }

    private HttpServletRequest signedInWith(List<String> permissions) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request))
                .thenReturn(Optional.of(new Principal(USER_ID, LoginEntrance.TENANT, TENANT_ID)));
        when(currentSessionUser.permissions(request)).thenReturn(Optional.of(permissions));
        return request;
    }
}

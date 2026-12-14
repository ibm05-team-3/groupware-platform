package com.goodlifecoder.groupware.tenant.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.dto.SessionResponseDTO;
import com.goodlifecoder.groupware.security.http.SessionCookieFactory;
import com.goodlifecoder.groupware.security.service.SignupService.EmailAlreadyUsedException;
import com.goodlifecoder.groupware.tenant.dto.InvitationEmailResponse;
import com.goodlifecoder.groupware.tenant.dto.InvitationSignupRequest;
import com.goodlifecoder.groupware.tenant.service.InvitationSignupService;
import com.goodlifecoder.groupware.tenant.service.InvitationSignupService.AccountSession;
import com.goodlifecoder.groupware.tenant.service.InvitationSignupService.InvitationLookup;
import com.goodlifecoder.groupware.tenant.service.InvitationSignupService.InvalidInvitationTokenException;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

@ExtendWith(MockitoExtension.class)
class InvitationSignupControllerTest {

    @Mock
    private InvitationSignupService invitationSignupService;
    @Mock
    private SessionCookieFactory sessionCookieFactory;
    @InjectMocks
    private InvitationSignupController controller;

    @Test
    void returnsTheInvitationEmail() {
        when(invitationSignupService.email("raw-token"))
                .thenReturn(new InvitationLookup("person@example.com", true));

        ResponseEntity<?> response = controller.email("raw-token");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(new InvitationEmailResponse("person@example.com", true));
    }

    @Test
    void opensAnAccountSession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(sessionCookieFactory.read(request)).thenReturn(Optional.empty());
        when(invitationSignupService.signup("raw-token", "secret", null))
                .thenReturn(new AccountSession("session-id", "user-id"));
        when(sessionCookieFactory.write("session-id")).thenReturn(ResponseCookie.from("session", "session-id").build());

        ResponseEntity<?> response = controller.signup(new InvitationSignupRequest("raw-token", "secret"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE)).contains("session-id");
        assertThat(response.getBody()).isEqualTo(new SessionResponseDTO(true, "user-id"));
    }

    @Test
    void mapsAnUnknownTokenToBadRequest() {
        when(invitationSignupService.email("missing")).thenThrow(new InvalidInvitationTokenException());

        ResponseEntity<?> response = controller.email("missing");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "INVALID_TOKEN"));
    }

    @Test
    void mapsAnExistingAccountToConflict() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(sessionCookieFactory.read(request)).thenReturn(Optional.empty());
        when(invitationSignupService.signup("raw-token", "secret", null)).thenThrow(new EmailAlreadyUsedException());

        ResponseEntity<?> response = controller.signup(new InvitationSignupRequest("raw-token", "secret"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "EMAIL_TAKEN"));
        verify(sessionCookieFactory, org.mockito.Mockito.never()).write(org.mockito.ArgumentMatchers.any());
    }
}

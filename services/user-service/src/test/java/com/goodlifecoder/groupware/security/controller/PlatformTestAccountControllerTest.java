package com.goodlifecoder.groupware.security.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.dto.PlatformTestAccountRequestDTO;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser.Principal;
import com.goodlifecoder.groupware.security.service.PlatformTestAccountService;
import com.goodlifecoder.groupware.security.service.PlatformTestAccountService.ForbiddenException;
import com.goodlifecoder.groupware.security.session.LoginEntrance;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class PlatformTestAccountControllerTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final List<String> PERMISSIONS = List.of("user:createTestAccount");
    private static final PlatformTestAccountRequestDTO REQUEST =
            new PlatformTestAccountRequestDTO("person@test.com", "secret");

    private final CurrentSessionUser currentSessionUser = mock(CurrentSessionUser.class);
    private final PlatformTestAccountService platformTestAccountService = mock(PlatformTestAccountService.class);
    private final PlatformTestAccountController controller =
            new PlatformTestAccountController(currentSessionUser, platformTestAccountService);

    @Test
    void requiresASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(currentSessionUser.principal(request)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.create(request, REQUEST);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(platformTestAccountService, never()).create(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void createsTheAccount() {
        MockHttpServletRequest request = signedIn();

        ResponseEntity<?> response = controller.create(request, REQUEST);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verify(platformTestAccountService).create(PERMISSIONS, "person@test.com", "secret");
    }

    @Test
    void mapsAMissingPermissionToForbidden() {
        MockHttpServletRequest request = signedIn();
        org.mockito.Mockito.doThrow(new ForbiddenException())
                .when(platformTestAccountService).create(PERMISSIONS, "person@test.com", "secret");

        ResponseEntity<?> response = controller.create(request, REQUEST);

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

package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.jwt.AccessTokenClaims;
import com.goodlifecoder.groupware.security.jwt.AccessTokenProvider;
import com.goodlifecoder.groupware.security.jwt.TokenContext;
import com.goodlifecoder.groupware.tenant.repository.InvitationRepository;
import com.goodlifecoder.groupware.tenant.service.InvitedEmployeeService.EmployeeLinkException;
import com.goodlifecoder.groupware.tenant.service.InvitedEmployeeService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.InvitedEmployeeService.InvalidUserIdException;
import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class InvitedEmployeeServiceTest {

    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final String USER_ID = "00000000-0000-0000-0000-0000000000bb";
    private static final String AUTHORIZATION = "Bearer access-token";
    private static final List<String> PERMISSIONS = List.of(InvitedEmployeeService.REGISTER_PERMISSION);
    private static final String HR_URL = "http://hr-service/internal/hr/employees/15/user-id";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer hr = MockRestServiceServer.bindTo(builder).build();
    private final InvitationRepository invitations = org.mockito.Mockito.mock(InvitationRepository.class);
    private final AccessTokenProvider tokens = org.mockito.Mockito.mock(AccessTokenProvider.class);
    private final InvitedEmployeeService service =
            new InvitedEmployeeService(builder.baseUrl("http://hr-service").build(), invitations, tokens);

    @Test
    void forwardsTheAuthorizationAndUserId() {
        String hrBody = "{\"id\":15,\"userId\":\"" + USER_ID + "\",\"updatedAt\":\"2026-12-02T00:00:00Z\"}";
        expectPut().andRespond(withSuccess(hrBody, MediaType.APPLICATION_JSON));

        ResponseEntity<?> response = register(TENANT_ID, PERMISSIONS, USER_ID);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(body(response)).isEqualTo(hrBody);
        verify(invitations).clearEmployeeId(TENANT_ID, 15L);
        hr.verify();
    }

    @Test
    void acceptsTheServiceWildcard() {
        expectPut().andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        ResponseEntity<?> response = register(TENANT_ID, List.of("user:*"), USER_ID);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(invitations).clearEmployeeId(TENANT_ID, 15L);
        hr.verify();
    }

    @Test
    void returnsNotFoundAsReceived() {
        String hrBody = "{\"code\":\"EMPLOYEE_NOT_FOUND\"}";
        expectPut().andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .body(hrBody));

        ResponseEntity<?> response = register(TENANT_ID, PERMISSIONS, USER_ID);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(body(response)).isEqualTo(hrBody);
        verify(invitations, never()).clearEmployeeId(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        hr.verify();
    }

    @Test
    void returnsConflictAsReceived() {
        String hrBody = "{\"code\":\"USER_ALREADY_LINKED\"}";
        expectPut().andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON)
                .body(hrBody));

        ResponseEntity<?> response = register(TENANT_ID, PERMISSIONS, USER_ID);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(body(response)).isEqualTo(hrBody);
        verify(invitations, never()).clearEmployeeId(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        hr.verify();
    }

    @Test
    void returnsUnavailableWhenHrCannotBeReached() {
        expectPut().andRespond(withException(new ConnectException("connection refused")));

        ResponseEntity<?> response = register(TENANT_ID, PERMISSIONS, USER_ID);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isEqualTo(Map.of("code", "HR_UNAVAILABLE"));
        verify(invitations, never()).clearEmployeeId(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        hr.verify();
    }

    @Test
    void rejectsAMissingPermissionBeforeCallingHr() {
        assertThatThrownBy(() -> register(TENANT_ID, List.of("hr:registerInvitedEmployee"), USER_ID))
                .isInstanceOf(ForbiddenException.class);

        hr.verify();
    }

    @Test
    void rejectsASessionWithoutATenantBeforeCallingHr() {
        assertThatThrownBy(() -> register(null, PERMISSIONS, USER_ID))
                .isInstanceOf(ForbiddenException.class);

        hr.verify();
    }

    @Test
    void rejectsAUserIdThatIsNotAUuidBeforeCallingHr() {
        assertThatThrownBy(() -> register(TENANT_ID, PERMISSIONS, "not-a-uuid"))
                .isInstanceOf(InvalidUserIdException.class);
        assertThatThrownBy(() -> register(TENANT_ID, PERMISSIONS, null))
                .isInstanceOf(InvalidUserIdException.class);

        hr.verify();
    }

    @Test
    void linkAcceptedAccountSendsATenantTokenForThatUser() {
        when(tokens.issueAccessToken(eq(USER_ID), eq(new AccessTokenClaims(
                TokenContext.TENANT, List.of(InvitedEmployeeService.HR_LINK_PERMISSION), TENANT_ID))))
                .thenReturn("minted");
        hr.expect(requestTo(HR_URL))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer minted"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"userId\":\"" + USER_ID + "\"}", JsonCompareMode.STRICT))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        service.linkAcceptedAccount(TENANT_ID, 15L, UUID.fromString(USER_ID));

        verify(invitations, never()).clearEmployeeId(any(), any());
        hr.verify();
    }

    @Test
    void linkAcceptedAccountRejectsWhenHrRefuses() {
        when(tokens.issueAccessToken(eq(USER_ID), any())).thenReturn("minted");
        hr.expect(requestTo(HR_URL)).andRespond(withStatus(HttpStatus.CONFLICT).body("{\"code\":\"USER_ALREADY_LINKED\"}"));

        assertThatThrownBy(() -> service.linkAcceptedAccount(TENANT_ID, 15L, UUID.fromString(USER_ID)))
                .isInstanceOfSatisfying(EmployeeLinkException.class, ex ->
                        assertThat(ex.code()).isEqualTo(InvitedEmployeeService.EMPLOYEE_LINK_FAILED));

        hr.verify();
    }

    @Test
    void linkAcceptedAccountRejectsWhenHrCannotBeReached() {
        when(tokens.issueAccessToken(eq(USER_ID), any())).thenReturn("minted");
        hr.expect(requestTo(HR_URL)).andRespond(withException(new ConnectException("connection refused")));

        assertThatThrownBy(() -> service.linkAcceptedAccount(TENANT_ID, 15L, UUID.fromString(USER_ID)))
                .isInstanceOfSatisfying(EmployeeLinkException.class, ex ->
                        assertThat(ex.code()).isEqualTo(InvitedEmployeeService.HR_UNAVAILABLE));

        hr.verify();
    }

    private ResponseEntity<?> register(UUID tenantId, List<String> permissions, String userId) {
        return service.register(tenantId, permissions, 15L, userId, AUTHORIZATION);
    }

    private org.springframework.test.web.client.ResponseActions expectPut() {
        return hr.expect(requestTo(HR_URL))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(header(HttpHeaders.AUTHORIZATION, AUTHORIZATION))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"userId\":\"" + USER_ID + "\"}", JsonCompareMode.STRICT));
    }

    private static String body(ResponseEntity<?> response) {
        return new String((byte[]) response.getBody(), StandardCharsets.UTF_8);
    }
}

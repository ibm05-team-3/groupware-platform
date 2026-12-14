package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.goodlifecoder.groupware.iam.entity.RoleScope;
import com.goodlifecoder.groupware.iam.entity.UserTenantRoleId;
import com.goodlifecoder.groupware.iam.repository.UserTenantRoleRepository;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipId;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.EmployeeNotFoundException;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.HrRejectedException;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.HrUnavailableException;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.MembershipNotFoundException;
import jakarta.persistence.EntityManager;
import java.net.ConnectException;
import java.util.List;
import java.util.Optional;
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

class EmployeeAssignmentServiceTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID ACCOUNT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final UUID PREVIOUS_ID = UUID.fromString("00000000-0000-0000-0000-0000000000cc");
    private static final String AUTHORIZATION = "Bearer access-token";
    private static final String LOOKUP_URL = "http://hr-service/internal/hr/employees?ids=15";
    private static final String USER_ID_URL = "http://hr-service/internal/hr/employees/15/user-id";
    private static final List<String> ASSIGN = List.of(EmployeeAssignmentService.ASSIGN_PERMISSION);
    private static final List<String> UNASSIGN = List.of(EmployeeAssignmentService.UNASSIGN_PERMISSION);

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer hr = MockRestServiceServer.bindTo(builder).build();
    private final UserTenantRoleRepository roles = org.mockito.Mockito.mock(UserTenantRoleRepository.class);
    private final UserTenantMembershipRepository memberships = org.mockito.Mockito.mock(UserTenantMembershipRepository.class);
    private final EntityManager entityManager = org.mockito.Mockito.mock(EntityManager.class);
    private final EmployeeAssignmentService service = new EmployeeAssignmentService(
            builder.baseUrl("http://hr-service").build(), roles, memberships, entityManager);

    @Test
    void assignAddsTheEmployeeRoleAndForwardsTheCallerToken() {
        whenCallerIsActive();
        whenMember(ACCOUNT_ID);
        when(roles.existsByIdUserIdAndIdTenantIdAndIdRole(ACCOUNT_ID, TENANT_ID, EmployeeAssignmentService.TENANT_MEMBER))
                .thenReturn(false);
        when(roles.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        expectLookup(null);
        expectPut().andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        ResponseEntity<byte[]> response = service.assign(CALLER_ID, TENANT_ID, ASSIGN, 15L, ACCOUNT_ID.toString(), AUTHORIZATION);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(roles).saveAndFlush(org.mockito.ArgumentMatchers.argThat(assignment ->
                EmployeeAssignmentService.TENANT_MEMBER.equals(assignment.getId().getRole())
                        && ACCOUNT_ID.equals(assignment.getId().getUserId())
                        && TENANT_ID.equals(assignment.getId().getTenantId())
                        && assignment.getScope() == RoleScope.TENANT));
        verify(roles, never()).deleteById(any());
        hr.verify();
    }

    @Test
    void assignRemovesThePreviousAccountRole() {
        whenCallerIsActive();
        whenMember(ACCOUNT_ID);
        when(roles.existsByIdUserIdAndIdTenantIdAndIdRole(ACCOUNT_ID, TENANT_ID, EmployeeAssignmentService.TENANT_MEMBER))
                .thenReturn(true);
        expectLookup(PREVIOUS_ID);
        expectPut().andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        service.assign(CALLER_ID, TENANT_ID, ASSIGN, 15L, ACCOUNT_ID.toString(), AUTHORIZATION);

        verify(roles, never()).saveAndFlush(any());
        verify(roles).deleteById(new UserTenantRoleId(PREVIOUS_ID, TENANT_ID, EmployeeAssignmentService.TENANT_MEMBER));
        hr.verify();
    }

    @Test
    void assignLeavesRolesUntouchedWhenHrRefuses() {
        whenCallerIsActive();
        whenMember(ACCOUNT_ID);
        when(roles.existsByIdUserIdAndIdTenantIdAndIdRole(ACCOUNT_ID, TENANT_ID, EmployeeAssignmentService.TENANT_MEMBER))
                .thenReturn(false);
        when(roles.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        expectLookup(null);
        expectPut().andRespond(withStatus(HttpStatus.CONFLICT).body("{\"code\":\"USER_ALREADY_LINKED\"}"));

        assertThatThrownBy(() -> service.assign(CALLER_ID, TENANT_ID, ASSIGN, 15L, ACCOUNT_ID.toString(), AUTHORIZATION))
                .isInstanceOfSatisfying(HrRejectedException.class, ex ->
                        assertThat(ex.response().getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        hr.verify();
    }

    @Test
    void assignRejectsAnAccountThatIsNotAMemberBeforeCallingHr() {
        whenCallerIsActive();
        when(memberships.findByIdUserIdAndIdTenantId(ACCOUNT_ID, TENANT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.assign(CALLER_ID, TENANT_ID, ASSIGN, 15L, ACCOUNT_ID.toString(), AUTHORIZATION))
                .isInstanceOf(MembershipNotFoundException.class);
        hr.verify();
    }

    @Test
    void unassignRemovesOnlyTheEmployeeRole() {
        whenCallerIsActive();
        expectLookup(ACCOUNT_ID);
        hr.expect(requestTo(USER_ID_URL))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(header(HttpHeaders.AUTHORIZATION, AUTHORIZATION))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        ResponseEntity<byte[]> response = service.unassign(CALLER_ID, TENANT_ID, UNASSIGN, 15L, AUTHORIZATION);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(roles).deleteById(new UserTenantRoleId(ACCOUNT_ID, TENANT_ID, EmployeeAssignmentService.TENANT_MEMBER));
        verify(roles, never()).saveAndFlush(any());
        hr.verify();
    }

    @Test
    void unassignSkipsTheRoleWhenTheEmployeeHasNoAccount() {
        whenCallerIsActive();
        expectLookup(null);
        hr.expect(requestTo(USER_ID_URL))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        service.unassign(CALLER_ID, TENANT_ID, UNASSIGN, 15L, AUTHORIZATION);

        verify(roles, never()).deleteById(any());
        hr.verify();
    }

    @Test
    void unassignReportsTheEmployeeMissing() {
        whenCallerIsActive();
        hr.expect(requestTo(LOOKUP_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"content\":[]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> service.unassign(CALLER_ID, TENANT_ID, UNASSIGN, 15L, AUTHORIZATION))
                .isInstanceOf(EmployeeNotFoundException.class);
        verify(roles, never()).deleteById(any());
        hr.verify();
    }

    @Test
    void reportsHrUnavailableWhenTheLookupCannotConnect() {
        whenCallerIsActive();
        hr.expect(requestTo(LOOKUP_URL)).andRespond(withException(new ConnectException("connection refused")));

        assertThatThrownBy(() -> service.unassign(CALLER_ID, TENANT_ID, UNASSIGN, 15L, AUTHORIZATION))
                .isInstanceOf(HrUnavailableException.class);
        verify(roles, never()).deleteById(any());
        hr.verify();
    }

    @Test
    void rejectsACallerWithoutTheAssignPermission() {
        assertThatThrownBy(() -> service.assign(CALLER_ID, TENANT_ID, List.of(), 15L, ACCOUNT_ID.toString(), AUTHORIZATION))
                .isInstanceOf(ForbiddenException.class);
        hr.verify();
    }

    private void expectLookup(UUID userId) {
        String linked = userId == null ? "null" : "\"" + userId + "\"";
        hr.expect(requestTo(LOOKUP_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, AUTHORIZATION))
                .andRespond(withSuccess("{\"content\":[{\"id\":15,\"userId\":" + linked + "}]}", MediaType.APPLICATION_JSON));
    }

    private org.springframework.test.web.client.ResponseActions expectPut() {
        return hr.expect(requestTo(USER_ID_URL))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(header(HttpHeaders.AUTHORIZATION, AUTHORIZATION))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"userId\":\"" + ACCOUNT_ID + "\"}", JsonCompareMode.STRICT));
    }

    private void whenCallerIsActive() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(membership(CALLER_ID)));
    }

    private void whenMember(UUID userId) {
        when(memberships.findByIdUserIdAndIdTenantId(userId, TENANT_ID)).thenReturn(Optional.of(membership(userId)));
    }

    private static UserTenantMembershipEntity membership(UUID userId) {
        return UserTenantMembershipEntity.builder()
                .id(new UserTenantMembershipId(userId, TENANT_ID))
                .status(MembershipStatus.ACTIVE)
                .tenant(TenantEntity.builder().status(TenantStatus.ACTIVE).build())
                .build();
    }
}

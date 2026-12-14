package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.iam.entity.UserTenantRoleEntity;
import com.goodlifecoder.groupware.iam.repository.UserTenantRoleRepository;
import com.goodlifecoder.groupware.security.service.AuthService;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.HrUnavailableException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.InvalidEmployeeIdException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.InvalidUserIdException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.MembershipNotFoundException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.RootMemberException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.UnlinkRejectedException;
import java.net.ConnectException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

class TenantMembershipRemovalServiceTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID TARGET_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final List<String> PERMISSIONS = List.of(TenantMembershipRemovalService.DELETE_PERMISSION);
    private static final String AUTHORIZATION = "Bearer access-token";
    private static final String HR_URL = "http://hr-service/internal/hr/employees/15/user-id";

    private final UserTenantMembershipRepository memberships = org.mockito.Mockito.mock(UserTenantMembershipRepository.class);
    private final UserTenantRoleRepository roles = org.mockito.Mockito.mock(UserTenantRoleRepository.class);
    private final AuthService authService = org.mockito.Mockito.mock(AuthService.class);
    private final RestClient.Builder hrBuilder = RestClient.builder();
    private final MockRestServiceServer hr = MockRestServiceServer.bindTo(hrBuilder).build();
    private final TenantMembershipRemovalService service = new TenantMembershipRemovalService(
            memberships, roles, authService, hrBuilder.baseUrl("http://hr-service").build());

    @Test
    void removesTheMembershipAndThatTenantsSessions() {
        UserTenantMembershipEntity target = membership(false, MembershipStatus.SUSPENDED);
        List<UserTenantRoleEntity> assignments = List.of(org.mockito.Mockito.mock(UserTenantRoleEntity.class));
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(TARGET_ID, TENANT_ID)).thenReturn(Optional.of(target));
        when(roles.findAllWithRoleByUserIdAndTenantId(TARGET_ID, TENANT_ID)).thenReturn(assignments);

        service.remove(CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), null, null);

        InOrder order = inOrder(roles, memberships, authService);
        order.verify(roles).deleteAll(assignments);
        order.verify(roles).flush();
        order.verify(memberships).delete(target);
        order.verify(authService).revokeTenant(TARGET_ID.toString(), TENANT_ID);
    }

    @Test
    void acceptsTheServiceWildcard() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(TARGET_ID, TENANT_ID))
                .thenReturn(Optional.of(membership(false, MembershipStatus.ACTIVE)));
        when(roles.findAllWithRoleByUserIdAndTenantId(TARGET_ID, TENANT_ID)).thenReturn(List.of());

        service.remove(CALLER_ID, TENANT_ID, List.of("user:*"), TARGET_ID.toString(), null, null);

        verify(authService).revokeTenant(TARGET_ID.toString(), TENANT_ID);
    }

    @Test
    void rejectsAMissingTenantOrPermissionOrInactiveCaller() {
        assertThatThrownBy(() -> service.remove(CALLER_ID, null, PERMISSIONS, TARGET_ID.toString(), null, null))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.remove(CALLER_ID, TENANT_ID, List.of("hr:deleteEmployeeUserId"), TARGET_ID.toString(), null, null))
                .isInstanceOf(ForbiddenException.class);

        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID))
                .thenReturn(Optional.of(membership(false, MembershipStatus.SUSPENDED)));
        assertThatThrownBy(() -> service.remove(CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), null, null))
                .isInstanceOf(ForbiddenException.class);
        verify(memberships, never()).delete(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsAUserIdThatIsNotAUuid() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));

        assertThatThrownBy(() -> service.remove(CALLER_ID, TENANT_ID, PERMISSIONS, "nope", null, null))
                .isInstanceOf(InvalidUserIdException.class);
        verify(roles, never()).deleteAll(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsAMissingMembership() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(TARGET_ID, TENANT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.remove(CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), null, null))
                .isInstanceOf(MembershipNotFoundException.class);
        verify(roles, never()).deleteAll(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void leavesTheRootMembership() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(TARGET_ID, TENANT_ID))
                .thenReturn(Optional.of(membership(true, MembershipStatus.ACTIVE)));

        assertThatThrownBy(() -> service.remove(CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), 15L, AUTHORIZATION))
                .isInstanceOf(RootMemberException.class);
        hr.verify();
        verify(memberships, never()).delete(org.mockito.ArgumentMatchers.any());
        verify(authService, never()).revokeTenant(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void removesMembershipAfterTheEmployeeLinkIsCleared() {
        UserTenantMembershipEntity target = membership(false, MembershipStatus.ACTIVE);
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(TARGET_ID, TENANT_ID)).thenReturn(Optional.of(target));
        when(roles.findAllWithRoleByUserIdAndTenantId(TARGET_ID, TENANT_ID)).thenReturn(List.of());
        hr.expect(requestTo(HR_URL))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(header(HttpHeaders.AUTHORIZATION, AUTHORIZATION))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        service.remove(CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), 15L, AUTHORIZATION);

        hr.verify();
        verify(memberships).delete(target);
        verify(authService).revokeTenant(TARGET_ID.toString(), TENANT_ID);
    }

    @Test
    void leavesMembershipWhenUnlinkIsRejected() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(TARGET_ID, TENANT_ID))
                .thenReturn(Optional.of(membership(false, MembershipStatus.ACTIVE)));
        hr.expect(requestTo(HR_URL))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withStatus(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"EMPLOYEE_NOT_FOUND\"}"));

        UnlinkRejectedException ex = org.assertj.core.api.Assertions.catchThrowableOfType(
                UnlinkRejectedException.class,
                () -> service.remove(CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), 15L, AUTHORIZATION));

        assertThat(ex.response().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(new String(ex.response().getBody(), java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("{\"code\":\"EMPLOYEE_NOT_FOUND\"}");
        verify(memberships, never()).delete(org.mockito.ArgumentMatchers.any());
        hr.verify();
    }

    @Test
    void leavesMembershipWhenHrIsDown() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(TARGET_ID, TENANT_ID))
                .thenReturn(Optional.of(membership(false, MembershipStatus.ACTIVE)));
        hr.expect(requestTo(HR_URL))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withException(new ConnectException("refused")));

        assertThatThrownBy(() -> service.remove(CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), 15L, AUTHORIZATION))
                .isInstanceOf(HrUnavailableException.class);
        verify(memberships, never()).delete(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsANonPositiveEmployeeIdBeforeCallingHr() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(TARGET_ID, TENANT_ID))
                .thenReturn(Optional.of(membership(false, MembershipStatus.ACTIVE)));

        assertThatThrownBy(() -> service.remove(CALLER_ID, TENANT_ID, PERMISSIONS, TARGET_ID.toString(), 0L, AUTHORIZATION))
                .isInstanceOf(InvalidEmployeeIdException.class);
        verify(memberships, never()).delete(org.mockito.ArgumentMatchers.any());
        hr.verify();
    }

    private static UserTenantMembershipEntity caller() {
        return membership(false, MembershipStatus.ACTIVE);
    }

    private static UserTenantMembershipEntity membership(boolean root, MembershipStatus status) {
        return UserTenantMembershipEntity.builder()
                .root(root)
                .status(status)
                .tenant(TenantEntity.builder().id(TENANT_ID).status(TenantStatus.ACTIVE).name("acme").slug("acme").build())
                .build();
    }
}

package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.iam.entity.UserTenantRoleEntity;
import com.goodlifecoder.groupware.iam.entity.UserTenantRoleId;
import com.goodlifecoder.groupware.iam.repository.UserTenantRoleRepository;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService.InvalidRoleException;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService.InvalidUserIdException;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService.MembershipNotFoundException;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService.RootAdminException;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TenantRoleAssignmentServiceTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID MEMBER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final List<String> PERMISSIONS = List.of(TenantRoleAssignmentService.ASSIGN_PERMISSION);

    private final UserTenantMembershipRepository memberships = org.mockito.Mockito.mock(UserTenantMembershipRepository.class);
    private final UserTenantRoleRepository tenantRoles = org.mockito.Mockito.mock(UserTenantRoleRepository.class);
    private final EntityManager entityManager = org.mockito.Mockito.mock(EntityManager.class);
    private final TenantRoleAssignmentService service =
            new TenantRoleAssignmentService(memberships, tenantRoles, entityManager);

    @Test
    void grantsARoleWhenTheMemberDoesNotHaveIt() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(MEMBER_ID, TENANT_ID)).thenReturn(Optional.of(member(false)));
        when(tenantRoles.existsByIdUserIdAndIdTenantIdAndIdRole(MEMBER_ID, TENANT_ID, "hr_drafter")).thenReturn(false);
        when(tenantRoles.saveAndFlush(org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(service.grant(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "hr_drafter")).isTrue();

        verify(tenantRoles).saveAndFlush(org.mockito.ArgumentMatchers.<UserTenantRoleEntity>argThat(assignment ->
                assignment.getId().equals(new UserTenantRoleId(MEMBER_ID, TENANT_ID, "hr_drafter"))));
        verify(entityManager).detach(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void leavesAnExistingRoleInPlace() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(MEMBER_ID, TENANT_ID)).thenReturn(Optional.of(member(false)));
        when(tenantRoles.existsByIdUserIdAndIdTenantIdAndIdRole(MEMBER_ID, TENANT_ID, "hr_drafter")).thenReturn(true);

        assertThat(service.grant(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "hr_drafter")).isFalse();

        verify(tenantRoles, never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void revokesARole() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(MEMBER_ID, TENANT_ID)).thenReturn(Optional.of(member(false)));
        UserTenantRoleId id = new UserTenantRoleId(MEMBER_ID, TENANT_ID, "hr_drafter");
        when(tenantRoles.existsById(id)).thenReturn(true);

        assertThat(service.revoke(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "hr_drafter")).isTrue();

        verify(tenantRoles).deleteById(id);
    }

    @Test
    void refusesToRemoveTheRootAdminRole() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(MEMBER_ID, TENANT_ID)).thenReturn(Optional.of(member(true)));

        assertThatThrownBy(() -> service.revoke(
                CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), TenantRoleAssignmentService.TENANT_ADMIN))
                .isInstanceOf(RootAdminException.class);
        verify(tenantRoles, never()).deleteById(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsARoleThisScreenDoesNotAssign() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));

        assertThatThrownBy(() -> service.grant(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "invited_member"))
                .isInstanceOf(InvalidRoleException.class);
        assertThatThrownBy(() -> service.grant(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "platform_admin"))
                .isInstanceOf(InvalidRoleException.class);
        assertThatThrownBy(() -> service.grant(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "tenant_member"))
                .isInstanceOf(InvalidRoleException.class);
        assertThatThrownBy(() -> service.revoke(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "tenant_member"))
                .isInstanceOf(InvalidRoleException.class);
    }

    @Test
    void rejectsAMissingMemberOrBadUserIdOrMissingPermission() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findByIdUserIdAndIdTenantId(MEMBER_ID, TENANT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.grant(CALLER_ID, TENANT_ID, PERMISSIONS, MEMBER_ID.toString(), "hr_drafter"))
                .isInstanceOf(MembershipNotFoundException.class);
        assertThatThrownBy(() -> service.grant(CALLER_ID, TENANT_ID, PERMISSIONS, "not-a-uuid", "hr_drafter"))
                .isInstanceOf(InvalidUserIdException.class);
        assertThatThrownBy(() -> service.grant(CALLER_ID, TENANT_ID, List.of("user:listTenantMemberships"), MEMBER_ID.toString(), "hr_drafter"))
                .isInstanceOf(ForbiddenException.class);
    }

    private static UserTenantMembershipEntity caller() {
        return member(false);
    }

    private static UserTenantMembershipEntity member(boolean root) {
        return UserTenantMembershipEntity.builder()
                .root(root)
                .status(MembershipStatus.ACTIVE)
                .tenant(TenantEntity.builder().id(TENANT_ID).status(TenantStatus.ACTIVE).name("acme").slug("acme").build())
                .build();
    }
}

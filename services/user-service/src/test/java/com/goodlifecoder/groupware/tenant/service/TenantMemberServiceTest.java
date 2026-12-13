package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.iam.entity.RoleScope;
import com.goodlifecoder.groupware.iam.entity.UserTenantRoleEntity;
import com.goodlifecoder.groupware.iam.entity.UserTenantRoleId;
import com.goodlifecoder.groupware.iam.repository.UserTenantRoleRepository;
import com.goodlifecoder.groupware.tenant.dto.TenantMemberResponse;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipId;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.tenant.service.TenantMemberService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.TenantMemberService.InvalidRoleException;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TenantMemberServiceTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID MEMBER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final List<String> PERMISSIONS = List.of(TenantMemberService.LIST_PERMISSION);

    private final UserTenantMembershipRepository memberships = org.mockito.Mockito.mock(UserTenantMembershipRepository.class);
    private final UserTenantRoleRepository tenantRoles = org.mockito.Mockito.mock(UserTenantRoleRepository.class);
    private final TenantMemberService service = new TenantMemberService(memberships, tenantRoles);

    @Test
    void returnsLoginAccountsInTheTenant() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findWithUserByTenantId(TENANT_ID)).thenReturn(List.of(
                member(MEMBER_ID, "person@example.com", MembershipStatus.SUSPENDED),
                member(CALLER_ID, "admin@example.com", MembershipStatus.ACTIVE),
                member(UUID.fromString("00000000-0000-0000-0000-0000000000cc"), null, MembershipStatus.ACTIVE)));

        List<TenantMemberResponse> response = service.list(CALLER_ID, TENANT_ID, PERMISSIONS);

        assertThat(response).containsExactly(
                new TenantMemberResponse(MEMBER_ID, "person@example.com", false, List.of(), null),
                new TenantMemberResponse(CALLER_ID, "admin@example.com", false, List.of(), null),
                new TenantMemberResponse(
                        UUID.fromString("00000000-0000-0000-0000-0000000000cc"),
                        "00000000-0000-0000-0000-0000000000cc",
                        false,
                        List.of(),
                        null));
        verify(memberships).findWithUserByTenantId(TENANT_ID);
    }

    @Test
    void usesUsersIdWhenTheEmailIsBlank() {
        UUID blankId = UUID.fromString("00000000-0000-0000-0000-0000000000cc");
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findWithUserByTenantId(TENANT_ID)).thenReturn(List.of(
                member(blankId, "  ", MembershipStatus.ACTIVE)));

        assertThat(service.list(CALLER_ID, TENANT_ID, PERMISSIONS))
                .containsExactly(new TenantMemberResponse(blankId, blankId.toString(), false, List.of(), null));
    }

    @Test
    void returnsAnEmptyListWhenTheTenantHasNoMembersWithEmail() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findWithUserByTenantId(TENANT_ID)).thenReturn(List.of());

        assertThat(service.list(CALLER_ID, TENANT_ID, PERMISSIONS)).isEmpty();
    }

    @Test
    void acceptsTheServiceWildcard() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findWithUserByTenantId(TENANT_ID)).thenReturn(List.of());

        assertThat(service.list(CALLER_ID, TENANT_ID, List.of("user:*"))).isEmpty();
    }

    @Test
    void returnsWhetherTheMemberIsRootAndWhichRolesTheyHave() {
        UserTenantMembershipEntity root = UserTenantMembershipEntity.builder()
                .id(new UserTenantMembershipId(CALLER_ID, TENANT_ID))
                .user(UserEntity.builder().id(CALLER_ID).email("admin@example.com").build())
                .tenant(TenantEntity.builder().id(TENANT_ID).status(TenantStatus.ACTIVE).name("acme").slug("acme").build())
                .status(MembershipStatus.ACTIVE)
                .root(true)
                .build();
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(root));
        when(memberships.findWithUserByTenantId(TENANT_ID)).thenReturn(List.of(root));
        when(tenantRoles.findByTenantId(TENANT_ID)).thenReturn(List.of(
                assignment(CALLER_ID, "tenant_admin"),
                assignment(CALLER_ID, "hr_drafter")));

        assertThat(service.list(CALLER_ID, TENANT_ID, PERMISSIONS)).containsExactly(
                new TenantMemberResponse(CALLER_ID, "admin@example.com", true, List.of("hr_drafter", "tenant_admin"), null));
    }

    @Test
    void returnsOnlyMembersWhoHaveTheRequestedRole() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findWithUserByTenantId(TENANT_ID)).thenReturn(List.of(
                member(CALLER_ID, "admin@example.com", MembershipStatus.ACTIVE),
                member(MEMBER_ID, "person@example.com", MembershipStatus.ACTIVE)));
        when(tenantRoles.findByTenantId(TENANT_ID)).thenReturn(List.of(
                assignment(CALLER_ID, "tenant_admin"),
                assignment(MEMBER_ID, "approval_drafter")));

        assertThat(service.list(CALLER_ID, TENANT_ID, PERMISSIONS, "approval_drafter")).containsExactly(
                new TenantMemberResponse(MEMBER_ID, "person@example.com", false, List.of("approval_drafter"), null));
    }

    @Test
    void rejectsARoleCodeThatIsNotAnIdentifier() {
        assertThatThrownBy(() -> service.list(CALLER_ID, TENANT_ID, PERMISSIONS, "승인"))
                .isInstanceOf(InvalidRoleException.class);
    }

    @Test
    void rejectsAMissingTenantOrPermissionOrInactiveCaller() {
        assertThatThrownBy(() -> service.list(CALLER_ID, null, PERMISSIONS)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.list(CALLER_ID, TENANT_ID, List.of("user:getTenantMembership")))
                .isInstanceOf(ForbiddenException.class);

        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID))
                .thenReturn(Optional.of(member(CALLER_ID, "admin@example.com", MembershipStatus.SUSPENDED)));
        assertThatThrownBy(() -> service.list(CALLER_ID, TENANT_ID, PERMISSIONS)).isInstanceOf(ForbiddenException.class);
    }

    private static UserTenantMembershipEntity caller() {
        return member(CALLER_ID, "admin@example.com", MembershipStatus.ACTIVE);
    }

    private static UserTenantMembershipEntity member(UUID userId, String email, MembershipStatus status) {
        return UserTenantMembershipEntity.builder()
                .id(new UserTenantMembershipId(userId, TENANT_ID))
                .user(UserEntity.builder().id(userId).email(email).build())
                .tenant(TenantEntity.builder().id(TENANT_ID).status(TenantStatus.ACTIVE).name("acme").slug("acme").build())
                .status(status)
                .build();
    }

    private static UserTenantRoleEntity assignment(UUID userId, String role) {
        return UserTenantRoleEntity.builder()
                .id(new UserTenantRoleId(userId, TENANT_ID, role))
                .scope(RoleScope.TENANT)
                .build();
    }
}

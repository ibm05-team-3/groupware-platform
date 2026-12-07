package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.tenant.dto.TenantMemberResponse;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipId;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.tenant.service.TenantMemberService.ForbiddenException;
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
    private final TenantMemberService service = new TenantMemberService(memberships);

    @Test
    void returnsLoginAccountsInTheTenant() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findWithUserByTenantId(TENANT_ID)).thenReturn(List.of(
                member(MEMBER_ID, "person@example.com", MembershipStatus.SUSPENDED),
                member(CALLER_ID, "admin@example.com", MembershipStatus.ACTIVE),
                member(UUID.fromString("00000000-0000-0000-0000-0000000000cc"), null, MembershipStatus.ACTIVE)));

        List<TenantMemberResponse> response = service.list(CALLER_ID, TENANT_ID, PERMISSIONS);

        assertThat(response).containsExactly(
                new TenantMemberResponse(MEMBER_ID, "person@example.com"),
                new TenantMemberResponse(CALLER_ID, "admin@example.com"),
                new TenantMemberResponse(
                        UUID.fromString("00000000-0000-0000-0000-0000000000cc"),
                        "00000000-0000-0000-0000-0000000000cc"));
        verify(memberships).findWithUserByTenantId(TENANT_ID);
    }

    @Test
    void usesUsersIdWhenTheEmailIsBlank() {
        UUID blankId = UUID.fromString("00000000-0000-0000-0000-0000000000cc");
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(caller()));
        when(memberships.findWithUserByTenantId(TENANT_ID)).thenReturn(List.of(
                member(blankId, "  ", MembershipStatus.ACTIVE)));

        assertThat(service.list(CALLER_ID, TENANT_ID, PERMISSIONS))
                .containsExactly(new TenantMemberResponse(blankId, blankId.toString()));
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
}

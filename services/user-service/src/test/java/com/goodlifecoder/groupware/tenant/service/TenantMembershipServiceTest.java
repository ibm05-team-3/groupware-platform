package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.tenant.dto.TenantMembershipResponse;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipService.InvalidUserIdException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipService.MembershipNotFoundException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TenantMembershipServiceTest {

    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final List<String> PERMISSIONS = List.of(TenantMembershipService.GET_PERMISSION);

    private final UserTenantMembershipRepository memberships = org.mockito.Mockito.mock(UserTenantMembershipRepository.class);
    private final TenantMembershipService service = new TenantMembershipService(memberships);

    @Test
    void returnsTheMembershipInTheTokenTenant() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(membership(MembershipStatus.SUSPENDED)));

        TenantMembershipResponse response = service.find(TENANT_ID, PERMISSIONS, USER_ID.toString());

        assertThat(response).isEqualTo(new TenantMembershipResponse(USER_ID, MembershipStatus.SUSPENDED));
        verify(memberships).findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID);
    }

    @Test
    void acceptsTheServiceWildcard() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(membership(MembershipStatus.ACTIVE)));

        TenantMembershipResponse response = service.find(TENANT_ID, List.of("user:*"), USER_ID.toString());

        assertThat(response.status()).isEqualTo(MembershipStatus.ACTIVE);
    }

    @Test
    void rejectsAMissingMembership() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.find(TENANT_ID, PERMISSIONS, USER_ID.toString()))
                .isInstanceOf(MembershipNotFoundException.class);
    }

    @Test
    void rejectsAMissingTenantOrPermission() {
        assertThatThrownBy(() -> service.find(null, PERMISSIONS, USER_ID.toString()))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.find(TENANT_ID, List.of("hr:updateEmployeeUserId"), USER_ID.toString()))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void rejectsAUserIdThatIsNotAUuid() {
        assertThatThrownBy(() -> service.find(TENANT_ID, PERMISSIONS, "nope"))
                .isInstanceOf(InvalidUserIdException.class);
    }

    private static UserTenantMembershipEntity membership(MembershipStatus status) {
        return UserTenantMembershipEntity.builder().status(status).build();
    }
}

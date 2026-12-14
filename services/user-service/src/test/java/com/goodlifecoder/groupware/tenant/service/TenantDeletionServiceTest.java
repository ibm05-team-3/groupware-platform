package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.service.AuthService;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.repository.InvitationRepository;
import com.goodlifecoder.groupware.tenant.repository.TenantRepository;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.tenant.service.TenantDeletionService.NotRootException;
import com.goodlifecoder.groupware.tenant.service.TenantDeletionService.SlugMismatchException;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class TenantDeletionServiceTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID OTHER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");

    private final UserTenantMembershipRepository memberships = Mockito.mock(UserTenantMembershipRepository.class);
    private final TenantRepository tenants = Mockito.mock(TenantRepository.class);
    private final InvitationRepository invitations = Mockito.mock(InvitationRepository.class);
    private final AuthService authService = Mockito.mock(AuthService.class);
    private final TenantDeletionService service = new TenantDeletionService(
            memberships, tenants, invitations, authService);

    @Test
    void rootSuspendsTheTenantAndRevokesItsSessions() {
        TenantEntity tenant = TenantEntity.builder().id(TENANT_ID).name("한빛물산").slug("hanbit").build();
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(root()));
        when(tenants.findById(TENANT_ID)).thenReturn(Optional.of(tenant));
        when(invitations.findByTenant_IdOrderByEmailAsc(TENANT_ID)).thenReturn(List.of());
        when(memberships.findWithUserByTenantId(TENANT_ID)).thenReturn(List.of(
                member(CALLER_ID),
                member(OTHER_ID)));

        service.suspend(CALLER_ID, TENANT_ID, " Hanbit ");

        assertThat(tenant.getStatus()).isEqualTo(TenantStatus.SUSPENDED);
        verify(tenants).saveAndFlush(tenant);
        verify(invitations).deleteAll(List.of());
        verify(authService).revokeTenant(CALLER_ID.toString(), TENANT_ID);
        verify(authService).revokeTenant(OTHER_ID.toString(), TENANT_ID);
    }

    @Test
    void rejectsACallerWhoIsNotRoot() {
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(member(CALLER_ID)));

        assertThatThrownBy(() -> service.suspend(CALLER_ID, TENANT_ID, "hanbit"))
                .isInstanceOf(NotRootException.class);

        verify(tenants, never()).saveAndFlush(Mockito.any());
        verify(authService, never()).revokeTenant(Mockito.any(), Mockito.any());
    }

    @Test
    void rejectsADifferentSlug() {
        TenantEntity tenant = TenantEntity.builder().id(TENANT_ID).name("한빛물산").slug("hanbit").build();
        when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID)).thenReturn(Optional.of(root()));
        when(tenants.findById(TENANT_ID)).thenReturn(Optional.of(tenant));

        assertThatThrownBy(() -> service.suspend(CALLER_ID, TENANT_ID, "other"))
                .isInstanceOf(SlugMismatchException.class);

        assertThat(tenant.getStatus()).isEqualTo(TenantStatus.ACTIVE);
        verify(tenants, never()).saveAndFlush(Mockito.any());
    }

    private static UserTenantMembershipEntity root() {
        return UserTenantMembershipEntity.builder().root(true).build();
    }

    private static UserTenantMembershipEntity member(UUID userId) {
        return UserTenantMembershipEntity.builder()
                .user(UserEntity.builder().id(userId).build())
                .root(false)
                .build();
    }
}

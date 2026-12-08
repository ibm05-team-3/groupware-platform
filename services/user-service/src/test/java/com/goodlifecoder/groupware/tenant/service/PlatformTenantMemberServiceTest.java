package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipId;
import com.goodlifecoder.groupware.tenant.repository.TenantRepository;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.AccountDisabledException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.AccountNotFoundException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.AlreadyMemberException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.InvalidRequestException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.TenantNotFoundException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.TenantSuspendedException;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

class PlatformTenantMemberServiceTest {

    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final List<String> PERMISSIONS = List.of(PlatformTenantMemberService.CREATE_PERMISSION);

    private final TenantRepository tenants = mock(TenantRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final UserTenantMembershipRepository memberships = mock(UserTenantMembershipRepository.class);
    private final PlatformTenantMemberService service = new PlatformTenantMemberService(tenants, users, memberships);

    @Test
    void addsAnActiveMembership() {
        TenantEntity tenant = tenant(TenantStatus.ACTIVE);
        UserEntity user = user(true);
        when(tenants.findBySlug("hanbit")).thenReturn(Optional.of(tenant));
        when(users.findByEmail("ada@example.com")).thenReturn(Optional.of(user));
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.empty());

        service.add(PERMISSIONS, " hanbit ", "  Ada@Example.com ");

        ArgumentCaptor<UserTenantMembershipEntity> saved = ArgumentCaptor.forClass(UserTenantMembershipEntity.class);
        verify(memberships).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getId()).isEqualTo(new UserTenantMembershipId(USER_ID, TENANT_ID));
        assertThat(saved.getValue().isRoot()).isFalse();
        assertThat(saved.getValue().getStatus()).isEqualTo(MembershipStatus.ACTIVE);
        assertThat(saved.getValue().getUser()).isSameAs(user);
        assertThat(saved.getValue().getTenant()).isSameAs(tenant);
    }

    @Test
    void acceptsTheServiceWildcard() {
        when(tenants.findBySlug("hanbit")).thenReturn(Optional.of(tenant(TenantStatus.ACTIVE)));
        when(users.findByEmail("ada@example.com")).thenReturn(Optional.of(user(true)));
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.empty());

        service.add(List.of("user:*"), "hanbit", "ada@example.com");

        verify(memberships).saveAndFlush(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsAMissingPermission() {
        assertThatThrownBy(() -> service.add(List.of("user:listUsers"), "hanbit", "ada@example.com"))
                .isInstanceOf(ForbiddenException.class);
        verify(tenants, never()).findBySlug(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsABlankEmail() {
        assertThatThrownBy(() -> service.add(PERMISSIONS, "hanbit", " "))
                .isInstanceOf(InvalidRequestException.class);
        verify(tenants, never()).findBySlug(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsAnUnknownTenant() {
        when(tenants.findBySlug("hanbit")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.add(PERMISSIONS, "hanbit", "ada@example.com"))
                .isInstanceOf(TenantNotFoundException.class);
        verify(users, never()).findByEmail(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsASuspendedTenant() {
        when(tenants.findBySlug("narae")).thenReturn(Optional.of(tenant(TenantStatus.SUSPENDED)));

        assertThatThrownBy(() -> service.add(PERMISSIONS, "narae", "ada@example.com"))
                .isInstanceOf(TenantSuspendedException.class);
        verify(users, never()).findByEmail(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsAnUnknownAccount() {
        when(tenants.findBySlug("hanbit")).thenReturn(Optional.of(tenant(TenantStatus.ACTIVE)));
        when(users.findByEmail("ada@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.add(PERMISSIONS, "hanbit", "ada@example.com"))
                .isInstanceOf(AccountNotFoundException.class);
        verify(memberships, never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsADisabledAccount() {
        when(tenants.findBySlug("hanbit")).thenReturn(Optional.of(tenant(TenantStatus.ACTIVE)));
        when(users.findByEmail("ada@example.com")).thenReturn(Optional.of(user(false)));

        assertThatThrownBy(() -> service.add(PERMISSIONS, "hanbit", "ada@example.com"))
                .isInstanceOf(AccountDisabledException.class);
        verify(memberships, never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsAnExistingMembership() {
        when(tenants.findBySlug("hanbit")).thenReturn(Optional.of(tenant(TenantStatus.ACTIVE)));
        when(users.findByEmail("ada@example.com")).thenReturn(Optional.of(user(true)));
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID))
                .thenReturn(Optional.of(mock(UserTenantMembershipEntity.class)));

        assertThatThrownBy(() -> service.add(PERMISSIONS, "hanbit", "ada@example.com"))
                .isInstanceOf(AlreadyMemberException.class);
        verify(memberships, never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void treatsADuplicateInsertAsAlreadyMember() {
        when(tenants.findBySlug("hanbit")).thenReturn(Optional.of(tenant(TenantStatus.ACTIVE)));
        when(users.findByEmail("ada@example.com")).thenReturn(Optional.of(user(true)));
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.empty());
        when(memberships.saveAndFlush(org.mockito.ArgumentMatchers.any()))
                .thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThatThrownBy(() -> service.add(PERMISSIONS, "hanbit", "ada@example.com"))
                .isInstanceOf(AlreadyMemberException.class);
    }

    private static TenantEntity tenant(TenantStatus status) {
        return TenantEntity.builder()
                .id(TENANT_ID)
                .name("한빛물류")
                .slug("hanbit")
                .status(status)
                .build();
    }

    private static UserEntity user(boolean enabled) {
        return UserEntity.builder()
                .id(USER_ID)
                .email("ada@example.com")
                .enabled(enabled)
                .build();
    }
}

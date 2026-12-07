package com.goodlifecoder.groupware.security.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.iam.entity.RoleScope;
import com.goodlifecoder.groupware.iam.entity.UserPlatformRoleEntity;
import com.goodlifecoder.groupware.iam.entity.UserPlatformRoleId;
import com.goodlifecoder.groupware.iam.repository.UserPlatformRoleRepository;
import com.goodlifecoder.groupware.security.service.PlatformRoleService.AssignmentNotFoundException;
import com.goodlifecoder.groupware.security.service.PlatformRoleService.ForbiddenException;
import com.goodlifecoder.groupware.security.service.PlatformRoleService.InvalidRoleException;
import com.goodlifecoder.groupware.security.service.PlatformRoleService.OwnAdminException;
import com.goodlifecoder.groupware.security.service.PlatformRoleService.UserNotFoundException;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class PlatformRoleServiceTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID MEMBER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final List<String> PERMISSIONS = List.of(PlatformRoleService.ASSIGN_PERMISSION);

    private final UserRepository users = org.mockito.Mockito.mock(UserRepository.class);
    private final UserPlatformRoleRepository platformRoles = org.mockito.Mockito.mock(UserPlatformRoleRepository.class);
    private final PlatformRoleService service = new PlatformRoleService(users, platformRoles);

    @Test
    void grantsAPlatformRole() {
        when(users.findById(MEMBER_ID)).thenReturn(Optional.of(member()));
        when(platformRoles.existsById(new UserPlatformRoleId(MEMBER_ID, "platform_reader"))).thenReturn(false);

        service.grant(CALLER_ID, PERMISSIONS, MEMBER_ID.toString(), "platform_reader");

        verify(platformRoles).saveAndFlush(org.mockito.ArgumentMatchers.<UserPlatformRoleEntity>argThat(assignment ->
                assignment.getId().equals(new UserPlatformRoleId(MEMBER_ID, "platform_reader"))
                        && assignment.getScope() == RoleScope.PLATFORM));
    }

    @Test
    void leavesAnExistingAssignmentInPlace() {
        when(users.findById(MEMBER_ID)).thenReturn(Optional.of(member()));
        when(platformRoles.existsById(new UserPlatformRoleId(MEMBER_ID, "platform_reader"))).thenReturn(true);

        service.grant(CALLER_ID, PERMISSIONS, MEMBER_ID.toString(), "platform_reader");

        verify(platformRoles, never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsACallerWithoutPermission() {
        assertThatThrownBy(() -> service.grant(CALLER_ID, List.of("user:listMembers"), MEMBER_ID.toString(), "platform_reader"))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void rejectsARoleTheDatabaseRefuses() {
        when(users.findById(MEMBER_ID)).thenReturn(Optional.of(member()));
        when(platformRoles.existsById(new UserPlatformRoleId(MEMBER_ID, "tenant_admin"))).thenReturn(false);
        when(platformRoles.saveAndFlush(org.mockito.ArgumentMatchers.any()))
                .thenThrow(new DataIntegrityViolationException("fk"));

        assertThatThrownBy(() -> service.grant(CALLER_ID, PERMISSIONS, MEMBER_ID.toString(), "tenant_admin"))
                .isInstanceOf(InvalidRoleException.class);
    }

    @Test
    void rejectsADisabledUser() {
        when(users.findById(MEMBER_ID)).thenReturn(Optional.of(UserEntity.builder().id(MEMBER_ID).enabled(false).build()));

        assertThatThrownBy(() -> service.grant(CALLER_ID, PERMISSIONS, MEMBER_ID.toString(), "platform_reader"))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void replacesARole() {
        when(users.findById(MEMBER_ID)).thenReturn(Optional.of(member()));
        when(platformRoles.existsById(new UserPlatformRoleId(MEMBER_ID, "platform_reader"))).thenReturn(true);
        when(platformRoles.existsById(new UserPlatformRoleId(MEMBER_ID, "platform_admin"))).thenReturn(false);

        service.replace(CALLER_ID, PERMISSIONS, MEMBER_ID.toString(), "platform_reader", "platform_admin");

        verify(platformRoles).saveAndFlush(org.mockito.ArgumentMatchers.<UserPlatformRoleEntity>argThat(assignment ->
                assignment.getId().equals(new UserPlatformRoleId(MEMBER_ID, "platform_admin"))));
        verify(platformRoles).deleteById(new UserPlatformRoleId(MEMBER_ID, "platform_reader"));
    }

    @Test
    void refusesToReplaceAMissingAssignment() {
        when(users.findById(MEMBER_ID)).thenReturn(Optional.of(member()));
        when(platformRoles.existsById(new UserPlatformRoleId(MEMBER_ID, "platform_reader"))).thenReturn(false);

        assertThatThrownBy(() -> service.replace(CALLER_ID, PERMISSIONS, MEMBER_ID.toString(), "platform_reader", "platform_admin"))
                .isInstanceOf(AssignmentNotFoundException.class);
    }

    @Test
    void refusesToChangeTheCallerOwnAdminRole() {
        when(users.findById(CALLER_ID)).thenReturn(Optional.of(UserEntity.builder().id(CALLER_ID).enabled(true).build()));

        assertThatThrownBy(() -> service.replace(
                CALLER_ID, PERMISSIONS, CALLER_ID.toString(), "platform_admin", "platform_reader"))
                .isInstanceOf(OwnAdminException.class);
    }

    @Test
    void revokesARole() {
        when(users.findById(MEMBER_ID)).thenReturn(Optional.of(member()));
        UserPlatformRoleId id = new UserPlatformRoleId(MEMBER_ID, "platform_reader");
        when(platformRoles.existsById(id)).thenReturn(true);

        service.revoke(CALLER_ID, PERMISSIONS, MEMBER_ID.toString(), "platform_reader");

        verify(platformRoles).deleteById(id);
    }

    @Test
    void refusesToRevokeTheCallerOwnAdminRole() {
        when(users.findById(CALLER_ID)).thenReturn(Optional.of(UserEntity.builder().id(CALLER_ID).enabled(true).build()));

        assertThatThrownBy(() -> service.revoke(CALLER_ID, PERMISSIONS, CALLER_ID.toString(), "platform_admin"))
                .isInstanceOf(OwnAdminException.class);

        verify(platformRoles, never()).deleteById(org.mockito.ArgumentMatchers.any());
    }

    private static UserEntity member() {
        return UserEntity.builder().id(MEMBER_ID).enabled(true).build();
    }
}

package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.iam.entity.UserTenantRoleEntity;
import com.goodlifecoder.groupware.iam.repository.UserTenantRoleRepository;
import com.goodlifecoder.groupware.security.service.AuthService;
import com.goodlifecoder.groupware.tenant.entity.EmployeeResignedEventEntity;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.repository.EmployeeResignedEventRepository;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.tenant.service.EmployeeResignedReleaseService.InvalidResignedEventException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;

class EmployeeResignedReleaseServiceTest {

    private static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");

    private final EmployeeResignedEventRepository events = Mockito.mock(EmployeeResignedEventRepository.class);
    private final UserTenantMembershipRepository memberships = Mockito.mock(UserTenantMembershipRepository.class);
    private final UserTenantRoleRepository roles = Mockito.mock(UserTenantRoleRepository.class);
    private final AuthService authService = Mockito.mock(AuthService.class);
    private final EmployeeResignedReleaseService service = new EmployeeResignedReleaseService(
            events, memberships, roles, authService);

    @Test
    void releasesRootMembershipAndRecordsTheEvent() {
        UserTenantMembershipEntity membership = Mockito.mock(UserTenantMembershipEntity.class);
        List<UserTenantRoleEntity> assignments = List.of(Mockito.mock(UserTenantRoleEntity.class));
        when(events.existsById(EVENT_ID)).thenReturn(false);
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(membership));
        when(roles.findAllWithRoleByUserIdAndTenantId(USER_ID, TENANT_ID)).thenReturn(assignments);

        service.release(EVENT_ID.toString(), TENANT_ID.toString(), USER_ID.toString());

        InOrder order = Mockito.inOrder(roles, memberships, authService, events);
        order.verify(roles).deleteAll(assignments);
        order.verify(roles).flush();
        order.verify(memberships).delete(membership);
        order.verify(memberships).flush();
        order.verify(authService).revokeTenant(USER_ID.toString(), TENANT_ID);
        order.verify(events).saveAndFlush(Mockito.any(EmployeeResignedEventEntity.class));
    }

    @Test
    void recordsTheEventWhenTheMembershipIsAlreadyGone() {
        when(events.existsById(EVENT_ID)).thenReturn(false);
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.empty());

        service.release(EVENT_ID.toString(), TENANT_ID.toString(), USER_ID.toString());

        verify(roles, never()).deleteAll(Mockito.any());
        verify(memberships, never()).delete(Mockito.any());
        verify(authService).revokeTenant(USER_ID.toString(), TENANT_ID);
        verify(events).saveAndFlush(Mockito.any(EmployeeResignedEventEntity.class));
    }

    @Test
    void ignoresAnEventThatWasAlreadyProcessed() {
        when(events.existsById(EVENT_ID)).thenReturn(true);

        service.release(EVENT_ID.toString(), TENANT_ID.toString(), USER_ID.toString());

        verify(memberships, never()).findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID);
        verify(authService, never()).revokeTenant(USER_ID.toString(), TENANT_ID);
        verify(events, never()).saveAndFlush(Mockito.any());
    }

    @Test
    void rejectsAnEventWithoutIds() {
        assertThatThrownBy(() -> service.release("not-a-uuid", TENANT_ID.toString(), USER_ID.toString()))
                .isInstanceOf(InvalidResignedEventException.class);

        verify(events, never()).existsById(Mockito.any());
        verify(memberships, never()).findByIdUserIdAndIdTenantId(Mockito.any(), Mockito.any());
    }
}

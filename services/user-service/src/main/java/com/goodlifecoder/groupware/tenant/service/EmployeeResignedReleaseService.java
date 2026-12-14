package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.iam.repository.UserTenantRoleRepository;
import com.goodlifecoder.groupware.security.service.AuthService;
import com.goodlifecoder.groupware.tenant.entity.EmployeeResignedEventEntity;
import com.goodlifecoder.groupware.tenant.repository.EmployeeResignedEventRepository;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 퇴직 발령으로 이미 퇴사한 계정의 그 테넌트 소속을 끊는다.
 * hr-service 가 employees.user_id 를 비운 뒤이므로 직원 API 는 다시 부르지 않는다.
 * 가입자 제거와 달리 루트도 끊는다. 루트를 남기면 퇴사 뒤에도 그 테넌트에 들어간다.
 * 소속을 지운 뒤에 요청 기록을 남긴다. 기록이 먼저 남고 처리가 끊기면 재시도가 소속을 건너뛴다.
 */
@Service
public class EmployeeResignedReleaseService {

    private final EmployeeResignedEventRepository events;
    private final UserTenantMembershipRepository memberships;
    private final UserTenantRoleRepository roles;
    private final AuthService authService;

    public EmployeeResignedReleaseService(
            EmployeeResignedEventRepository events,
            UserTenantMembershipRepository memberships,
            UserTenantRoleRepository roles,
            AuthService authService
    ) {
        this.events = events;
        this.memberships = memberships;
        this.roles = roles;
        this.authService = authService;
    }

    /** event_id, tenant_id, user_id 가 UUID 가 아니면 거절한다. 같은 event_id 는 아무것도 하지 않는다. */
    @Transactional
    public void release(String eventId, String tenantId, String userId) {
        UUID event = uuid(eventId);
        UUID tenant = uuid(tenantId);
        UUID accountId = uuid(userId);
        if (events.existsById(event)) {
            return;
        }
        memberships.findByIdUserIdAndIdTenantId(accountId, tenant).ifPresent(membership -> {
            roles.deleteAll(roles.findAllWithRoleByUserIdAndTenantId(accountId, tenant));
            roles.flush();
            memberships.delete(membership);
            memberships.flush();
        });
        authService.revokeTenant(accountId.toString(), tenant);
        events.saveAndFlush(new EmployeeResignedEventEntity(event, tenant, accountId));
    }

    private static UUID uuid(String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidResignedEventException();
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            throw new InvalidResignedEventException();
        }
    }

    /** 메시지에 처리할 식별자가 없다. 다시 받아도 되지 않는다. */
    public static class InvalidResignedEventException extends RuntimeException {
    }
}

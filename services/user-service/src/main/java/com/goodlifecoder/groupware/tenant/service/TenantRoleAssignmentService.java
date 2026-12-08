package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.iam.entity.RoleScope;
import com.goodlifecoder.groupware.iam.entity.UserTenantRoleEntity;
import com.goodlifecoder.groupware.iam.entity.UserTenantRoleId;
import com.goodlifecoder.groupware.iam.repository.UserTenantRoleRepository;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 고객사 관리자가 가입자에게 테넌트 역할을 붙이거나 뺀다.
 * 직원 역할은 직원 배정과 초대 수락이 맞춘다. 여기서 바꾸지 않는다.
 * 초대 수락 계정 역할은 여기서 바꾸지 않는다.
 * 루트 가입자의 관리자 역할은 빼지 않는다.
 */
@Service
public class TenantRoleAssignmentService {

    static final String ASSIGN_PERMISSION = "user:assignTenantRole";
    static final String TENANT_ADMIN = "tenant_admin";
    private static final String SERVICE_WILDCARD = "user:*";
    private static final Set<String> ASSIGNABLE = Set.of(
            TENANT_ADMIN,
            "hr_drafter",
            "hr_approver",
            "payroll_drafter",
            "payroll_approver",
            "attendance_drafter",
            "attendance_approver",
            "approval_drafter",
            "approval_approver");

    private final UserTenantMembershipRepository memberships;
    private final UserTenantRoleRepository tenantRoles;
    private final EntityManager entityManager;

    public TenantRoleAssignmentService(
            UserTenantMembershipRepository memberships,
            UserTenantRoleRepository tenantRoles,
            EntityManager entityManager
    ) {
        this.memberships = memberships;
        this.tenantRoles = tenantRoles;
        this.entityManager = entityManager;
    }

    /**
     * 이 테넌트의 역할을 붙인다. 이미 있으면 그대로 둔다.
     * 호출자는 활성 소속이고 user:assignTenantRole 이 있어야 한다.
     * 배정할 수 없는 코드면 400, 소속이 없으면 404 다.
     * 역할 행을 만들었으면 true 다.
     */
    @Transactional
    public boolean grant(UUID callerId, UUID tenantId, Collection<String> permissions, String userId, String roleCode) {
        UUID accountId = requireTarget(callerId, tenantId, permissions, userId, roleCode);
        if (tenantRoles.existsByIdUserIdAndIdTenantIdAndIdRole(accountId, tenantId, roleCode)) {
            return false;
        }
        UserTenantRoleEntity saved = tenantRoles.saveAndFlush(UserTenantRoleEntity.builder()
                .id(new UserTenantRoleId(accountId, tenantId, roleCode))
                .scope(RoleScope.TENANT)
                .build());
        entityManager.detach(saved);
        return true;
    }

    /**
     * 이 테넌트의 역할을 뺀다. 없어도 그대로 둔다.
     * 루트 가입자의 tenant_admin 은 409 다.
     * 역할 행을 지웠으면 true 다.
     */
    @Transactional
    public boolean revoke(UUID callerId, UUID tenantId, Collection<String> permissions, String userId, String roleCode) {
        UUID accountId = requireTarget(callerId, tenantId, permissions, userId, roleCode);
        if (TENANT_ADMIN.equals(roleCode) && target(accountId, tenantId).isRoot()) {
            throw new RootAdminException();
        }
        UserTenantRoleId id = new UserTenantRoleId(accountId, tenantId, roleCode);
        if (!tenantRoles.existsById(id)) {
            return false;
        }
        tenantRoles.deleteById(id);
        tenantRoles.flush();
        return true;
    }

    /** 호출자와 대상 소속, 역할 코드를 확인한다. */
    private UUID requireTarget(
            UUID callerId,
            UUID tenantId,
            Collection<String> permissions,
            String userId,
            String roleCode
    ) {
        requireCaller(callerId, tenantId, permissions);
        if (roleCode == null || !ASSIGNABLE.contains(roleCode)) {
            throw new InvalidRoleException();
        }
        UUID accountId = parseUserId(userId);
        target(accountId, tenantId);
        return accountId;
    }

    /** 세션 테넌트의 활성 소속과 API 권한을 확인한다. */
    private void requireCaller(UUID callerId, UUID tenantId, Collection<String> permissions) {
        if (callerId == null || tenantId == null || !allowed(permissions)) {
            throw new ForbiddenException();
        }
        memberships.findByIdUserIdAndIdTenantId(callerId, tenantId)
                .filter(membership -> membership.getStatus() == MembershipStatus.ACTIVE
                        && membership.getTenant() != null
                        && membership.getTenant().getStatus() == TenantStatus.ACTIVE)
                .orElseThrow(ForbiddenException::new);
    }

    /** 역할을 받을 가입자. 이 테넌트 소속이 아니면 404 다. */
    private UserTenantMembershipEntity target(UUID userId, UUID tenantId) {
        return memberships.findByIdUserIdAndIdTenantId(userId, tenantId)
                .orElseThrow(MembershipNotFoundException::new);
    }

    /** 정확한 API 권한 또는 이 서비스의 와일드카드만 통과한다. */
    private static boolean allowed(Collection<String> permissions) {
        return permissions != null
                && (permissions.contains(ASSIGN_PERMISSION) || permissions.contains(SERVICE_WILDCARD));
    }

    /** UUID 가 아니면 거절한다. */
    private static UUID parseUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new InvalidUserIdException();
        }
        try {
            return UUID.fromString(userId);
        } catch (IllegalArgumentException ex) {
            throw new InvalidUserIdException();
        }
    }

    /** 토큰에 tenant_id 가 없거나 user:assignTenantRole 이 없거나 호출자가 활성 소속이 아니다. */
    public static class ForbiddenException extends RuntimeException {
    }

    /** userId 가 없거나 UUID 가 아니다. */
    public static class InvalidUserIdException extends RuntimeException {
    }

    /** 이 화면에서 붙일 수 없는 역할 코드다. */
    public static class InvalidRoleException extends RuntimeException {
    }

    /** 그 테넌트 소속이 없다. */
    public static class MembershipNotFoundException extends RuntimeException {
    }

    /** 루트 가입자의 관리자 역할은 뺄 수 없다. */
    public static class RootAdminException extends RuntimeException {
    }
}

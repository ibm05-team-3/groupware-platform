package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.iam.entity.UserTenantRoleEntity;
import com.goodlifecoder.groupware.iam.entity.UserTenantRoleId;
import com.goodlifecoder.groupware.iam.repository.UserTenantRoleRepository;
import com.goodlifecoder.groupware.tenant.dto.TenantMemberResponse;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 고객사 관리자가 현재 테넌트의 가입자를 본다.
 * 대기 중인 초대는 여기 없고, 소속 행이 있는 로그인 계정만 있다.
 */
@Service
public class TenantMemberService {

    static final String LIST_PERMISSION = "user:listTenantMemberships";
    private static final String SERVICE_WILDCARD = "user:*";
    private static final Pattern ROLE_CODE = Pattern.compile("^[a-z][a-z0-9_]*$");

    private final UserTenantMembershipRepository memberships;
    private final UserTenantRoleRepository tenantRoles;

    public TenantMemberService(
            UserTenantMembershipRepository memberships,
            UserTenantRoleRepository tenantRoles
    ) {
        this.memberships = memberships;
        this.tenantRoles = tenantRoles;
    }

    /** 역할 조건 없이 가입자를 돌려준다. 이메일이 없으면 users.id 를 쓴다. */
    @Transactional(readOnly = true)
    public List<TenantMemberResponse> list(UUID callerId, UUID tenantId, Collection<String> permissions) {
        return list(callerId, tenantId, permissions, null);
    }

    /**
     * 토큰 테넌트의 가입자를 돌려준다. roleCode 가 있으면 그 역할이 붙은 가입자만 남긴다.
     * 호출자는 그 테넌트의 활성 소속이고 user:listTenantMemberships 가 있어야 한다.
     * 역할 코드 형식이 아니면 거절한다.
     */
    @Transactional(readOnly = true)
    public List<TenantMemberResponse> list(
            UUID callerId, UUID tenantId, Collection<String> permissions, String roleCode
    ) {
        String code = roleCode(roleCode);
        if (callerId == null || tenantId == null || !allowed(permissions)) {
            throw new ForbiddenException();
        }
        memberships.findByIdUserIdAndIdTenantId(callerId, tenantId)
                .filter(membership -> membership.getStatus() == MembershipStatus.ACTIVE
                        && membership.getTenant() != null
                        && membership.getTenant().getStatus() == TenantStatus.ACTIVE)
                .orElseThrow(ForbiddenException::new);
        Map<UUID, List<String>> rolesByUser = rolesByUser(tenantId);
        List<TenantMemberResponse> members = memberships.findWithUserByTenantId(tenantId).stream()
                .map(membership -> label(membership, rolesByUser))
                .filter(Objects::nonNull)
                .toList();
        if (code == null) {
            return members;
        }
        return members.stream()
                .filter(member -> member.roles().contains(code))
                .toList();
    }

    /** 빈 값은 조건 없음. 소문자 역할 코드가 아니면 거절한다. */
    private static String roleCode(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return null;
        }
        if (!ROLE_CODE.matcher(roleCode).matches()) {
            throw new InvalidRoleException();
        }
        return roleCode;
    }

    /** 이 테넌트의 역할을 가입자별로 모은다. 코드 순이다. */
    private Map<UUID, List<String>> rolesByUser(UUID tenantId) {
        Map<UUID, List<String>> grouped = new HashMap<>();
        for (UserTenantRoleEntity assignment : tenantRoles.findByTenantId(tenantId)) {
            UserTenantRoleId id = assignment.getId();
            if (id == null || id.getUserId() == null || id.getRole() == null || id.getRole().isBlank()) {
                continue;
            }
            grouped.computeIfAbsent(id.getUserId(), ignored -> new ArrayList<>()).add(id.getRole());
        }
        for (List<String> roles : grouped.values()) {
            roles.sort(Comparator.naturalOrder());
        }
        return grouped;
    }

    /** 이메일, 없으면 users.id. 역할이 없으면 빈 목록이다. */
    private static TenantMemberResponse label(
            UserTenantMembershipEntity membership,
            Map<UUID, List<String>> rolesByUser
    ) {
        if (membership.getId() == null || membership.getId().getUserId() == null) {
            return null;
        }
        UUID userId = membership.getId().getUserId();
        String email = membership.getUser() == null ? null : membership.getUser().getEmail();
        List<String> roles = rolesByUser.getOrDefault(userId, List.of());
        return new TenantMemberResponse(
                userId,
                blank(email) ? userId.toString() : email,
                membership.isRoot(),
                roles,
                membership.getCreatedAt());
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /** 정확한 API 권한 또는 이 서비스의 와일드카드만 통과한다. */
    private static boolean allowed(Collection<String> permissions) {
        return permissions != null
                && (permissions.contains(LIST_PERMISSION) || permissions.contains(SERVICE_WILDCARD));
    }

    /** 토큰에 tenant_id 가 없거나 user:listTenantMemberships 가 없거나 호출자가 활성 소속이 아니다. */
    public static class ForbiddenException extends RuntimeException {
    }

    /** 역할 코드가 소문자 식별자가 아니다. */
    public static class InvalidRoleException extends RuntimeException {
    }
}

package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.tenant.dto.TenantMembershipResponse;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import java.util.Collection;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 고객사 관리자가 로그인 계정의 현재 테넌트 소속을 확인한다.
 */
@Service
public class TenantMembershipService {

    static final String GET_PERMISSION = "user:getTenantMembership";
    private static final String SERVICE_WILDCARD = "user:*";

    private final UserTenantMembershipRepository memberships;

    public TenantMembershipService(UserTenantMembershipRepository memberships) {
        this.memberships = memberships;
    }

    /**
     * 토큰의 테넌트에서 userId 의 소속을 찾는다.
     * 테넌트나 user:getTenantMembership 이 없으면 403, UUID 가 아니면 400, 행이 없으면 404 다.
     */
    @Transactional(readOnly = true)
    public TenantMembershipResponse find(UUID tenantId, Collection<String> permissions, String userId) {
        if (tenantId == null || !allowed(permissions)) {
            throw new ForbiddenException();
        }
        UUID accountId = parseUserId(userId);
        return memberships.findByIdUserIdAndIdTenantId(accountId, tenantId)
                .map(membership -> new TenantMembershipResponse(accountId, membership.getStatus()))
                .orElseThrow(MembershipNotFoundException::new);
    }

    /** 정확한 API 권한 또는 이 서비스의 와일드카드만 통과한다. */
    private static boolean allowed(Collection<String> permissions) {
        return permissions != null
                && (permissions.contains(GET_PERMISSION) || permissions.contains(SERVICE_WILDCARD));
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

    /** 토큰에 tenant_id 가 없거나 user:getTenantMembership 이 없다. */
    public static class ForbiddenException extends RuntimeException {
    }

    /** userId 가 없거나 UUID 가 아니다. */
    public static class InvalidUserIdException extends RuntimeException {
    }

    /** 이 테넌트에 소속 행이 없다. */
    public static class MembershipNotFoundException extends RuntimeException {
    }
}

package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.tenant.dto.TenantMemberResponse;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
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

    private final UserTenantMembershipRepository memberships;

    public TenantMemberService(UserTenantMembershipRepository memberships) {
        this.memberships = memberships;
    }

    /**
     * 토큰 테넌트의 가입자를 이메일 순으로 돌려준다.
     * 호출자는 그 테넌트의 활성 소속이고 user:listTenantMemberships 가 있어야 한다.
     * 소속이 없으면 빈 목록이다.
     */
    @Transactional(readOnly = true)
    public List<TenantMemberResponse> list(UUID callerId, UUID tenantId, Collection<String> permissions) {
        if (callerId == null || tenantId == null || !allowed(permissions)) {
            throw new ForbiddenException();
        }
        memberships.findByIdUserIdAndIdTenantId(callerId, tenantId)
                .filter(membership -> membership.getStatus() == MembershipStatus.ACTIVE
                        && membership.getTenant() != null
                        && membership.getTenant().getStatus() == TenantStatus.ACTIVE)
                .orElseThrow(ForbiddenException::new);
        return memberships.findWithUserByTenantId(tenantId).stream()
                .filter(membership -> membership.getUser() != null
                        && membership.getUser().getEmail() != null
                        && !membership.getUser().getEmail().isBlank())
                .map(membership -> new TenantMemberResponse(
                        membership.getId().getUserId(),
                        membership.getUser().getEmail()))
                .toList();
    }

    /** 정확한 API 권한 또는 이 서비스의 와일드카드만 통과한다. */
    private static boolean allowed(Collection<String> permissions) {
        return permissions != null
                && (permissions.contains(LIST_PERMISSION) || permissions.contains(SERVICE_WILDCARD));
    }

    /** 토큰에 tenant_id 가 없거나 user:listTenantMemberships 가 없거나 호출자가 활성 소속이 아니다. */
    public static class ForbiddenException extends RuntimeException {
    }
}

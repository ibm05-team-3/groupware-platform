package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.security.service.AuthService;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.repository.InvitationRepository;
import com.goodlifecoder.groupware.tenant.repository.TenantRepository;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 테넌트를 만든 루트가 그 테넌트의 입장을 막는다.
 * 행과 주소 이름은 남긴다. 다른 관리자에게 권한을 주지 않는다. 루트는 역할이 아니다.
 */
@Service
public class TenantDeletionService {

    private final UserTenantMembershipRepository memberships;
    private final TenantRepository tenants;
    private final InvitationRepository invitations;
    private final AuthService authService;

    public TenantDeletionService(
            UserTenantMembershipRepository memberships,
            TenantRepository tenants,
            InvitationRepository invitations,
            AuthService authService
    ) {
        this.memberships = memberships;
        this.tenants = tenants;
        this.invitations = invitations;
        this.authService = authService;
    }

    /**
     * 토큰 테넌트를 멈춘다. 수락 전 초대를 지우고, 그 테넌트에 들어간 세션을 끊는다.
     * 호출자가 루트가 아니거나 주소 이름이 다르면 바꾸지 않는다.
     */
    @Transactional
    public void suspend(UUID callerId, UUID tenantId, String slug) {
        if (callerId == null || tenantId == null) {
            throw new ForbiddenException();
        }
        UserTenantMembershipEntity membership = memberships.findByIdUserIdAndIdTenantId(callerId, tenantId)
                .orElseThrow(NotRootException::new);
        if (!membership.isRoot()) {
            throw new NotRootException();
        }
        TenantEntity tenant = tenants.findById(tenantId).orElseThrow(TenantNotFoundException::new);
        String keptSlug = slug == null ? "" : slug.trim().toLowerCase();
        if (!keptSlug.equals(tenant.getSlug())) {
            throw new SlugMismatchException();
        }
        tenant.suspend();
        tenants.saveAndFlush(tenant);
        invitations.deleteAll(invitations.findByTenant_IdOrderByEmailAsc(tenantId));
        invitations.flush();
        for (UserTenantMembershipEntity member : memberships.findWithUserByTenantId(tenantId)) {
            if (member.getUser() == null || member.getUser().getId() == null) {
                continue;
            }
            authService.revokeTenant(member.getUser().getId().toString(), tenantId);
        }
    }

    /** 회사 안이 아니다. */
    public static class ForbiddenException extends RuntimeException {
    }

    /** 호출자가 이 테넌트의 루트가 아니다. */
    public static class NotRootException extends RuntimeException {
    }

    /** 테넌트 행이 없다. */
    public static class TenantNotFoundException extends RuntimeException {
    }

    /** 확인한 주소 이름이 이 테넌트와 다르다. */
    public static class SlugMismatchException extends RuntimeException {
    }
}

package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.tenant.dto.PlatformTenantResponse;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.repository.TenantRepository;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 본사 테넌트 목록. 입장이 막힌 테넌트도 포함한다.
 *
 * @author 조휘재
 * 작성일: 2026-12-08
 */
@Service
public class PlatformTenantService {

    static final String LIST_PERMISSION = "user:listTenants";
    private static final String SERVICE_WILDCARD = "user:*";

    private final TenantRepository tenants;

    public PlatformTenantService(TenantRepository tenants) {
        this.tenants = tenants;
    }

    /**
     * 만든 시각이 최근인 테넌트부터 돌려준다. 테넌트가 없으면 빈 목록이다.
     * 호출자는 user:listTenants 가 있어야 한다.
     */
    @Transactional(readOnly = true)
    public List<PlatformTenantResponse> list(Collection<String> permissions) {
        if (!allowed(permissions)) {
            throw new ForbiddenException();
        }
        return tenants.findAllByOrderByCreatedAtDescIdDesc().stream()
                .map(PlatformTenantService::toResponse)
                .toList();
    }

    private static PlatformTenantResponse toResponse(TenantEntity tenant) {
        return new PlatformTenantResponse(
                tenant.getName(),
                tenant.getSlug(),
                tenant.getStatus().name(),
                tenant.getCreatedAt());
    }

    /** 정확한 API 권한 또는 이 서비스의 와일드카드만 통과한다. */
    private static boolean allowed(Collection<String> permissions) {
        return permissions != null
                && (permissions.contains(LIST_PERMISSION) || permissions.contains(SERVICE_WILDCARD));
    }

    /** 토큰에 user:listTenants 가 없다. */
    public static class ForbiddenException extends RuntimeException {
    }
}

package com.goodlifecoder.groupware.security;

import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * [클래스] TenantContext — 검증된 JWT의 회사·회원·접근 범위·권한을 담는 불변 인증 주체.
 * 호출하는 쪽: TenantJwtAuthenticationConverter(생성), 향후 급여 서비스와 PermissionChecker(조회).
 * 데이터 이동: JWT 클레임 → SecurityContext의 principal → 서비스의 tenantId 인자.
 * 요청 바디·쿼리에서는 값을 읽지 않고 별도 ThreadLocal도 만들지 않는다.
 */
public record TenantContext(UUID tenantId, String userId, String context, Set<String> permissions) {

    /** 변환기가 전달한 권한을 복사해 요청 처리 중 권한이 바뀌지 않도록 보관한다. */
    public TenantContext {
        permissions = Set.copyOf(permissions);
    }

    /**
     * 서비스 → 현재 인증 주체 조회. 입력 없음 / 출력: 검증된 TenantContext.
     * SecurityContext가 없거나 다른 인증 방식이면 403으로 종료하여 임의 테넌트 사용을 막는다.
     */
    public static TenantContext current() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof TenantContext tenant) {
            return tenant;
        }
        throw new AccessDeniedException("검증된 사용자 정보가 필요합니다.");
    }
}

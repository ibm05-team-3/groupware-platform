package com.goodlifecoder.groupware.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 컨트롤러의 @PreAuthorize("@perm.has(authentication, 'approval:createForm')") 표현식에서
 * JWT의 context("tenant")와 permissions 배열을 검사하는 빈.
 *
 * 직원용 기능(결재 기본 기능, 메신저)은 hr 의 권한 "hr:getMyEmployee" 로 검사한다.
 * 직원 역할(tenant_member)만 갖는 권한을 빌려 쓰는 것이므로, hr 에서 이름이나 부여 대상을 바꾸면 여기도 바꿔야 한다.
 *
 * 팀 공통 규칙:
 * - 권한 형식은 "서비스명:API명" (예: approval:createForm)
 * - 와일드카드는 API 자리에만 허용 ("approval:*"는 approval 서비스의 모든 API 허용)
 */
@Component("perm")
public class PermissionChecker {

    /**
     * 테넌트 컨텍스트 토큰이 지정된 권한(또는 해당 서비스의 와일드카드 권한)을 가졌는지 검사한다.
     */
    public boolean has(Authentication authentication, String requiredPermission) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            return false;
        }
        if (!"tenant".equals(jwt.getClaimAsString("context"))) {
            return false;
        }
        String tenantId = jwt.getClaimAsString("tenant_id");
        if (tenantId == null || tenantId.isBlank()) {
            return false;
        }
        return matches(jwt.getClaimAsStringList("permissions"), requiredPermission);
    }

    /** 권한 목록이 요구 권한을 만족하는지 판정한다. (정확 일치 또는 "{서비스명}:*" 일치) */
    public static boolean matches(List<String> grantedPermissions, String requiredPermission) {
        if (grantedPermissions == null || grantedPermissions.isEmpty() || requiredPermission == null) {
            return false;
        }
        int colon = requiredPermission.indexOf(':');
        String serviceWildcard = colon > 0 ? requiredPermission.substring(0, colon) + ":*" : null;

        for (String granted : grantedPermissions) {
            if (requiredPermission.equals(granted)) {
                return true;
            }
            if (serviceWildcard != null && serviceWildcard.equals(granted)) {
                return true;
            }
        }
        return false;
    }
}
package com.goodlifecoder.groupware.security;

import com.goodlifecoder.groupware.common.exception.ApiException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * 현재 요청의 JWT 토큰에서 테넌트 ID, 회원 ID, 권한 목록을 안전하게 꺼내는 컴포넌트.
 * 클라이언트가 보낸 바디/쿼리의 tenant_id는 절대 사용하지 않고 오직 서명 검증된 JWT 클레임만 신뢰한다.
 */
@Component
public class CurrentTenantUser {

    /**
     * 검증된 테넌트 컨텍스트 사용자 정보.
     *
     * @param tenantId      JWT tenant_id 클레임 (회사 식별자)
     * @param userId        JWT sub 클레임 (user-service 회원 식별자)
     * @param permissions   JWT permissions 클레임 (예: ["approval:*"])
     * @param rawBearerToken 타 서비스(hr-service 등) RestClient 호출 시 그대로 전달할 원본 Bearer 토큰
     */
    public record Principal(
            UUID tenantId,
            UUID userId,
            List<String> permissions,
            String rawBearerToken
    ) {
        /** 특정 권한(또는 approval:* 와일드카드) 보유 여부를 반환한다. */
        public boolean hasPermission(String required) {
            return PermissionChecker.matches(this.permissions, required);
        }
    }

    /**
     * 현재 스레드의 SecurityContext에서 테넌트 사용자를 추출한다.
     * context가 "tenant"가 아니거나 tenant_id/sub가 유효한 UUID가 아니면 403 예외를 던진다.
     */
    public Principal require() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw ApiException.forbidden("UNAUTHENTICATED", "유효한 인증 토큰이 필요합니다.");
        }

        // 회사 안(tenant) 컨텍스트 토큰만 전자결재 API에 접근할 수 있다.
        String context = jwt.getClaimAsString("context");
        if (!"tenant".equals(context)) {
            throw ApiException.forbidden("TENANT_CONTEXT_REQUIRED", "회사를 선택한 상태에서만 이용할 수 있습니다.");
        }

        UUID tenantId = parseUuid(jwt.getClaimAsString("tenant_id"), "INVALID_TENANT_TOKEN");
        UUID userId = parseUuid(jwt.getSubject(), "INVALID_USER_TOKEN");
        List<String> permissions = jwt.getClaimAsStringList("permissions");

        return new Principal(
                tenantId,
                userId,
                permissions == null ? List.of() : List.copyOf(permissions),
                "Bearer " + jwt.getTokenValue()
        );
    }

    private static UUID parseUuid(String value, String errorCode) {
        if (value == null || value.isBlank()) {
            throw ApiException.forbidden(errorCode, "토큰에 필수 식별자가 누락되었습니다.");
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            throw ApiException.forbidden(errorCode, "토큰의 식별자 형식이 올바르지 않습니다.");
        }
    }
}
package com.goodlifecoder.groupware.security;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * [클래스] TenantJwtAuthenticationConverter — 서명 검증 후 클레임을 인증 주체로 변환한다.
 * 호출하는 쪽: Resource Server / 호출하는 대상: TenantContext, TenantAuthenticationToken.
 * 입력은 JwtDecoder를 통과한 JWT뿐이며 요청 값은 참조하지 않는다. 잘못된 클레임은 401이다.
 */
@Component
public class TenantJwtAuthenticationConverter implements Converter<Jwt, TenantAuthenticationToken> {

    /**
     * Resource Server → (여기) → SecurityContext에 저장할 토큰 반환.
     * sub·context·permissions와 tenant 범위의 UUID를 검사한다. account는 변환 후 경로 인가에서 403.
     */
    @Override
    public TenantAuthenticationToken convert(Jwt jwt) {
        // 1) 접근 범위와 회원을 확인: 누락·잘못된 타입을 임의 기본값으로 바꾸지 않는다.
        Object contextClaim = jwt.getClaims().get("context");
        Object subject = jwt.getClaims().get("sub");
        if (!(contextClaim instanceof String context)
                || !Set.of("tenant", "account", "platform").contains(context)
                || !(subject instanceof String userId) || userId.isBlank()) {
            throw invalidClaims();
        }
        // 2) tenant의 회사 키만 UUID로 해석: 다른 범위의 토큰에는 회사 키가 없어야 한다.
        UUID tenantId = null;
        Object tenantClaim = jwt.getClaims().get("tenant_id");
        if ("tenant".equals(context)) {
            if (tenantClaim == null) throw new org.springframework.security.access.AccessDeniedException("회사 정보가 필요합니다.");
            try {
                if (!(tenantClaim instanceof String value)) {
                    throw invalidClaims();
                }
                tenantId = UUID.fromString(value);
                if (!tenantId.toString().equalsIgnoreCase(value)) {
                    throw invalidClaims();
                }
            } catch (IllegalArgumentException ex) {
                throw invalidClaims();
            }
        } else if (tenantClaim != null) {
            throw invalidClaims();
        }
        // 3) 문자열 배열만 권한으로 복사: 문자열 한 개나 다른 타입을 권한으로 승격하지 않는다.
        if (!(jwt.getClaims().get("permissions") instanceof Collection<?> values)) {
            throw invalidClaims();
        }
        Set<String> permissions = new HashSet<>();
        for (Object value : values) {
            if (!(value instanceof String permission) || permission.isBlank()) {
                throw invalidClaims();
            }
            permissions.add(permission);
        }
        return new TenantAuthenticationToken(jwt, new TenantContext(tenantId, userId, context, permissions));
    }

    /** 클레임 오류 → Resource Server의 인증 실패 처리 → 401 ProblemDetail. 토큰 값은 노출하지 않는다. */
    private static OAuth2AuthenticationException invalidClaims() {
        return new OAuth2AuthenticationException(new OAuth2Error("invalid_token"), "토큰 클레임이 올바르지 않습니다.");
    }
}

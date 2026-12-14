package com.goodlifecoder.groupware.hr.common.security;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Set;
import java.util.UUID;

/**
 * 서명·발급자·만료를 확인한 액세스 토큰의 값 (AccessTokenFilter 가 요청에 넣는다).
 * tenantId 는 회사 안(context=tenant) 토큰에만 있다.
 */
public record AccessToken(UUID userId, UUID tenantId, String context, Set<String> permissions) {

    static final String REQUEST_ATTRIBUTE = AccessToken.class.getName();

    /** 이 요청의 검증된 토큰. 토큰 없이 온 요청이면 null */
    public static AccessToken from(HttpServletRequest request) {
        return (AccessToken) request.getAttribute(REQUEST_ATTRIBUTE);
    }

    /** 팀 규칙: 권한 이름은 서비스명:API명, 와일드카드는 API 자리에만 (예: hr:*) */
    public boolean hasPermission(String permission) {
        return permissions.contains(permission)
                || permissions.contains(permission.substring(0, permission.indexOf(':') + 1) + "*");
    }
}

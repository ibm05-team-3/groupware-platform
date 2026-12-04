package com.goodlifecoder.groupware.hr.common.security;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Optional;
import java.util.UUID;

/**
 * 요청에서 로그인 회원 id(토큰 sub)를 알아내는 방법. TenantResolver 와 같은 방식.
 *
 * 운영: 검증된 액세스 토큰의 sub (AccessTokenResolvers). 토큰이 없으면 회원 id 가 필요한 API(내 직원 id)는 401
 */
public interface CurrentUserResolver {
    Optional<UUID> resolve(HttpServletRequest request);
}

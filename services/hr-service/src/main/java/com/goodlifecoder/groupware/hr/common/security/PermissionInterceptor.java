package com.goodlifecoder.groupware.hr.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * @RequirePermission 검사. 팀 규칙: API 통과는 토큰의 permissions 로만 판단 (user-service 에 다시 묻지 않음).
 *
 * 토큰 없는 요청은 로컬 고정 테넌트(hr.tenant.fixed-id)가 켜져 있을 때만 통과 → 로그인 화면이 없는 로컬 개발·테스트용.
 * 운영 설정에서 fixed-id 를 빼면 토큰 없는 요청은 모두 401.
 * 토큰이 있으면 항상 검사하고, 권한 표시가 없는 API 는 막는다 (표시를 빠뜨린 API 가 열리지 않게).
 */
@Component
public class PermissionInterceptor implements HandlerInterceptor {

    private final boolean allowWithoutToken;

    public PermissionInterceptor(@Value("${hr.tenant.fixed-id:}") String fixedTenantId) {
        this.allowWithoutToken = StringUtils.hasText(fixedTenantId);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true; // 정적 리소스 등 컨트롤러가 아닌 요청
        }
        AccessToken token = AccessToken.from(request);
        if (token == null) {
            if (allowWithoutToken) {
                return true;
            }
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인 정보가 없습니다. 인증되지 않은 요청입니다.");
        }
        // hr API 는 모두 회사 데이터 → 회사 안 토큰만. 회사 밖·본사 토큰(tenant_id 없음)이 로컬 고정 테넌트로 넘어가지 않게 여기서 막는다
        if (!"tenant".equals(token.context()) || token.tenantId() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "회사 안에서 발급된 토큰이 아닙니다.");
        }
        RequirePermission required = method.getMethodAnnotation(RequirePermission.class);
        if (required == null || !token.hasPermission(required.value())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "권한이 없습니다.");
        }
        return true;
    }
}

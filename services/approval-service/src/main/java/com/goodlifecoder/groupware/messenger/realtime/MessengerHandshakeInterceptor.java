package com.goodlifecoder.groupware.messenger.realtime;

import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import com.goodlifecoder.groupware.messenger.service.MessengerIdentity;
import com.goodlifecoder.groupware.messenger.service.MessengerIdentityResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * WebSocket 연결 인증.
 * 업그레이드 요청도 일반 HTTP 요청이라 Spring Security 필터가 먼저 JWT(Bearer)를 검증한다.
 * (브라우저는 쿠키만 보내고, 게이트웨이가 그것을 Authorization: Bearer 로 바꿔 넘긴다.)
 * 여기서는 그 결과로 tenant 컨텍스트와 직원 권한(hr:getMyEmployee)을 확인하고,
 * 연결이 살아 있는 동안 쓸 신원(employeeId)과 토큰 만료 시각을 세션 속성에 넣는다.
 * 토큰은 연결 시점에만 검증되므로 만료 시각이 지나면 MessengerSessionRegistry.closeExpired 가 연결을 닫는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MessengerHandshakeInterceptor implements HandshakeInterceptor {

    public static final String PERMISSION_CONNECT = "hr:getMyEmployee";

    /** exp 클레임이 없는 토큰에 적용할 보수적 수명 */
    private static final Duration FALLBACK_LIFETIME = Duration.ofMinutes(10);

    private final CurrentTenantUser currentTenantUser;
    private final MessengerIdentityResolver identityResolver;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        try {
            Principal principal = currentTenantUser.require();
            if (!principal.hasPermission(PERMISSION_CONNECT)) {
                throw ApiException.forbidden("FORBIDDEN", "메신저에 접속할 권한이 없습니다.");
            }
            MessengerIdentity identity = identityResolver.resolve(principal);

            attributes.put(MessengerSessionRegistry.ATTR_IDENTITY, identity);
            attributes.put(MessengerSessionRegistry.ATTR_EXPIRES_AT, expiresAt());
            return true;
        } catch (ApiException ex) {
            log.debug("메신저 WebSocket 접속 거부: {} {}", ex.getStatus(), ex.getCode());
            response.setStatusCode(ex.getStatus());
            return false;
        }
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // 할 일 없음
    }

    private static Instant expiresAt() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt && jwt.getExpiresAt() != null) {
            return jwt.getExpiresAt();
        }
        return Instant.now().plus(FALLBACK_LIFETIME);
    }
}

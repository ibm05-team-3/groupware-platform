package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.jwt.AccessTokenProvider;
import com.goodlifecoder.groupware.tenant.service.TenantMemberService;
import com.goodlifecoder.groupware.tenant.service.TenantMemberService.ForbiddenException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 고객사 관리자의 테넌트 가입자 목록.
 */
@RestController
public class TenantMemberController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final CurrentSessionUser currentSessionUser;
    private final TenantMemberService tenantMemberService;
    private final AccessTokenProvider accessTokenProvider;

    public TenantMemberController(
            CurrentSessionUser currentSessionUser,
            TenantMemberService tenantMemberService,
            AccessTokenProvider accessTokenProvider
    ) {
        this.currentSessionUser = currentSessionUser;
        this.tenantMemberService = tenantMemberService;
        this.accessTokenProvider = accessTokenProvider;
    }

    /**
     * 세션 또는 Bearer 토큰 테넌트의 가입자를 돌려준다.
     * roleCode 가 있으면 그 역할이 붙은 가입자만 돌려준다.
     * 세션과 Bearer 를 모두 읽지 못하면 401, 권한이 없으면 403, 역할 코드가 잘못되면 400.
     * 가입자가 없으면 빈 목록이다.
     */
    @GetMapping("/user/memberships")
    public ResponseEntity<?> list(
            HttpServletRequest request,
            @RequestParam(name = "roleCode", required = false) String roleCode
    ) {
        Caller caller = sessionCaller(request).or(() -> bearerCaller(request)).orElse(null);
        if (caller == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            return ResponseEntity.ok(tenantMemberService.list(
                    caller.userId(), caller.tenantId(), caller.permissions(), roleCode));
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (TenantMemberService.InvalidRoleException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_ROLE"));
        }
    }

    /** 브라우저 세션. 회원이나 권한이 없으면 비운다. */
    private Optional<Caller> sessionCaller(HttpServletRequest request) {
        CurrentSessionUser.Principal principal = currentSessionUser.principal(request).orElse(null);
        List<String> permissions = currentSessionUser.permissions(request).orElse(null);
        if (principal == null || permissions == null) {
            return Optional.empty();
        }
        return Optional.of(new Caller(principal.userId(), principal.tenantId(), permissions));
    }

    /** 다른 서비스가 그대로 넘긴 Authorization. 회원이 UUID 가 아니면 비운다. */
    private Optional<Caller> bearerCaller(HttpServletRequest request) {
        return bearer(request.getHeader(HttpHeaders.AUTHORIZATION))
                .flatMap(accessTokenProvider::verify)
                .filter(token -> token.userId() != null)
                .map(token -> new Caller(token.userId(), token.tenantId(), token.permissions()));
    }

    /** Bearer 값만 꺼낸다. 없거나 비어 있으면 비운다. */
    private static Optional<String> bearer(String authorization) {
        if (authorization == null
                || !authorization.startsWith(BEARER_PREFIX)
                || authorization.substring(BEARER_PREFIX.length()).isBlank()) {
            return Optional.empty();
        }
        return Optional.of(authorization.substring(BEARER_PREFIX.length()).trim());
    }

    /** 목록 조회에 넘길 호출자. 세션과 Bearer 가 같은 모양이다. */
    private record Caller(UUID userId, UUID tenantId, List<String> permissions) {
    }
}

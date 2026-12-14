package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.jwt.AccessTokenProvider;
import com.goodlifecoder.groupware.tenant.service.EmployeeListService;
import com.goodlifecoder.groupware.tenant.service.EmployeeListService.ForbiddenException;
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
 * 멤버십 화면의 직원 목록. 받은 Authorization 을 인사 서비스로 넘긴다.
 */
@RestController
public class EmployeeListController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final CurrentSessionUser currentSessionUser;
    private final EmployeeListService employeeListService;
    private final AccessTokenProvider accessTokenProvider;

    public EmployeeListController(
            CurrentSessionUser currentSessionUser,
            EmployeeListService employeeListService,
            AccessTokenProvider accessTokenProvider
    ) {
        this.currentSessionUser = currentSessionUser;
        this.employeeListService = employeeListService;
        this.accessTokenProvider = accessTokenProvider;
    }

    /**
     * 세션 또는 Bearer 토큰 회사의 직원을 200명씩 돌려준다.
     * 세션과 Bearer 를 모두 읽지 못하면 401, 권한이 없으면 403.
     */
    @GetMapping("/user/employees")
    public ResponseEntity<?> list(
            HttpServletRequest request,
            @RequestParam(name = "page", defaultValue = "0") int page
    ) {
        Caller caller = sessionCaller(request).or(() -> bearerCaller(request)).orElse(null);
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (caller == null || !isBearer(authorization)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            return employeeListService.list(
                    caller.userId(), caller.tenantId(), caller.permissions(), authorization, page);
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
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

    /** Bearer 토큰이 붙어 있는 헤더만 넘긴다. */
    private static boolean isBearer(String authorization) {
        return authorization != null
                && authorization.startsWith(BEARER_PREFIX)
                && !authorization.substring(BEARER_PREFIX.length()).isBlank();
    }
}

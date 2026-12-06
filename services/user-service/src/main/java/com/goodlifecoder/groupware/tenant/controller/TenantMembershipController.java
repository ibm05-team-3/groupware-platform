package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.jwt.AccessTokenProvider;
import com.goodlifecoder.groupware.security.jwt.AccessTokenProvider.VerifiedAccessToken;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipService;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipService.InvalidUserIdException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipService.MembershipNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 고객사 관리자의 테넌트 소속 확인. 호출하는 서비스가 받은 Authorization 을 그대로 받는다.
 */
@RestController
public class TenantMembershipController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final AccessTokenProvider accessTokenProvider;
    private final TenantMembershipService tenantMembershipService;

    public TenantMembershipController(
            AccessTokenProvider accessTokenProvider,
            TenantMembershipService tenantMembershipService
    ) {
        this.accessTokenProvider = accessTokenProvider;
        this.tenantMembershipService = tenantMembershipService;
    }

    /**
     * 토큰 테넌트에서 userId 의 소속을 돌려준다.
     * Bearer 를 읽지 못하면 401, 권한이나 테넌트가 없으면 403, UUID 가 아니면 400, 소속이 없으면 404.
     */
    @GetMapping("/internal/user/memberships/{userId}")
    public ResponseEntity<?> membership(HttpServletRequest request, @PathVariable("userId") String userId) {
        Optional<VerifiedAccessToken> token = bearer(request.getHeader(HttpHeaders.AUTHORIZATION))
                .flatMap(accessTokenProvider::verify);
        if (token.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            return ResponseEntity.ok(tenantMembershipService.find(
                    token.get().tenantId(),
                    token.get().permissions(),
                    userId));
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (InvalidUserIdException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_USER_ID"));
        } catch (MembershipNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "MEMBERSHIP_NOT_FOUND"));
        }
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
}

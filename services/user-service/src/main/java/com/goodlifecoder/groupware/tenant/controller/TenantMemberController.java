package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.tenant.service.TenantMemberService;
import com.goodlifecoder.groupware.tenant.service.TenantMemberService.ForbiddenException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 고객사 관리자의 테넌트 가입자 목록.
 */
@RestController
public class TenantMemberController {

    private final CurrentSessionUser currentSessionUser;
    private final TenantMemberService tenantMemberService;

    public TenantMemberController(CurrentSessionUser currentSessionUser, TenantMemberService tenantMemberService) {
        this.currentSessionUser = currentSessionUser;
        this.tenantMemberService = tenantMemberService;
    }

    /**
     * 세션 테넌트의 가입자를 돌려준다.
     * 세션이 없으면 401, 권한이 없으면 403. 가입자가 없으면 빈 목록이다.
     */
    @GetMapping("/user/memberships")
    public ResponseEntity<?> list(HttpServletRequest request) {
        CurrentSessionUser.Principal principal = currentSessionUser.principal(request).orElse(null);
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        List<String> permissions = currentSessionUser.permissions(request).orElse(null);
        if (permissions == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            return ResponseEntity.ok(tenantMemberService.list(principal.userId(), principal.tenantId(), permissions));
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        }
    }
}

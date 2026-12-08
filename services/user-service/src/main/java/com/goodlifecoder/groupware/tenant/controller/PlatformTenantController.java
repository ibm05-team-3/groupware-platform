package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantService;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantService.ForbiddenException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 본사 테넌트 목록. 본사 세션과 user:listTenants 가 있어야 한다.
 *
 * @author 조휘재
 * 작성일: 2026-12-08
 */
@RestController
public class PlatformTenantController {

    private final CurrentSessionUser currentSessionUser;
    private final PlatformTenantService platformTenantService;

    public PlatformTenantController(
            CurrentSessionUser currentSessionUser,
            PlatformTenantService platformTenantService
    ) {
        this.currentSessionUser = currentSessionUser;
        this.platformTenantService = platformTenantService;
    }

    /**
     * 활성 테넌트와 입장이 막힌 테넌트. 세션이 없으면 401, 권한이 없으면 403.
     * 테넌트가 없으면 빈 목록이다.
     */
    @GetMapping("/platform/tenants")
    public ResponseEntity<?> list(HttpServletRequest request) {
        if (currentSessionUser.principal(request).isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        List<String> permissions = currentSessionUser.permissions(request).orElse(null);
        if (permissions == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            return ResponseEntity.ok(platformTenantService.list(permissions));
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        }
    }
}

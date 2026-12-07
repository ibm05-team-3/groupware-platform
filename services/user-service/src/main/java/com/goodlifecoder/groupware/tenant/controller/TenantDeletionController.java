package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.SessionCookieFactory;
import com.goodlifecoder.groupware.tenant.dto.TenantDeleteRequest;
import com.goodlifecoder.groupware.tenant.service.TenantDeletionService;
import com.goodlifecoder.groupware.tenant.service.TenantDeletionService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.TenantDeletionService.NotRootException;
import com.goodlifecoder.groupware.tenant.service.TenantDeletionService.SlugMismatchException;
import com.goodlifecoder.groupware.tenant.service.TenantDeletionService.TenantNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 테넌트를 만든 루트가 현재 테넌트의 입장을 막는다.
 * 세션이 없으면 401, 루트가 아니면 403, 주소 이름이 다르면 400, 테넌트가 없으면 404.
 * 성공하면 그 브라우저 세션 쿠키를 만료시킨다.
 */
@RestController
public class TenantDeletionController {

    private final CurrentSessionUser currentSessionUser;
    private final TenantDeletionService tenantDeletionService;
    private final SessionCookieFactory sessionCookieFactory;

    public TenantDeletionController(
            CurrentSessionUser currentSessionUser,
            TenantDeletionService tenantDeletionService,
            SessionCookieFactory sessionCookieFactory
    ) {
        this.currentSessionUser = currentSessionUser;
        this.tenantDeletionService = tenantDeletionService;
        this.sessionCookieFactory = sessionCookieFactory;
    }

    /** 세션 테넌트를 멈춘다. 본문은 확인할 주소 이름이다. */
    @PostMapping("/user/tenant-deletion")
    public ResponseEntity<?> delete(
            HttpServletRequest request,
            HttpServletResponse response,
            @RequestBody(required = false) TenantDeleteRequest body
    ) {
        CurrentSessionUser.Principal principal = currentSessionUser.principal(request).orElse(null);
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            tenantDeletionService.suspend(
                    principal.userId(),
                    principal.tenantId(),
                    body == null ? null : body.slug());
            response.addHeader(HttpHeaders.SET_COOKIE, sessionCookieFactory.clear().toString());
            return ResponseEntity.noContent().build();
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (NotRootException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "NOT_ROOT"));
        } catch (SlugMismatchException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "SLUG_MISMATCH"));
        } catch (TenantNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "TENANT_NOT_FOUND"));
        }
    }
}

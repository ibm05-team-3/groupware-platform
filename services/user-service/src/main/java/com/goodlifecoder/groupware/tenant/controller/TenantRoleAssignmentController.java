package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.SessionCookieFactory;
import com.goodlifecoder.groupware.security.service.AuthService;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService.InvalidRoleException;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService.InvalidUserIdException;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService.MembershipNotFoundException;
import com.goodlifecoder.groupware.tenant.service.TenantRoleAssignmentService.RootAdminException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 고객사 관리자가 가입자의 테넌트 역할을 붙이거나 뺀다.
 */
@RestController
public class TenantRoleAssignmentController {

    private final CurrentSessionUser currentSessionUser;
    private final SessionCookieFactory sessionCookieFactory;
    private final AuthService authService;
    private final TenantRoleAssignmentService tenantRoleAssignmentService;

    public TenantRoleAssignmentController(
            CurrentSessionUser currentSessionUser,
            SessionCookieFactory sessionCookieFactory,
            AuthService authService,
            TenantRoleAssignmentService tenantRoleAssignmentService
    ) {
        this.currentSessionUser = currentSessionUser;
        this.sessionCookieFactory = sessionCookieFactory;
        this.authService = authService;
        this.tenantRoleAssignmentService = tenantRoleAssignmentService;
    }

    /**
     * 세션 테넌트에서 userId 에게 roleCode 를 붙인다.
     * 세션이 없으면 401, 권한이 없으면 403, 코드나 UUID 가 아니면 400, 소속이 없으면 404.
     * 직원 역할과 초대 수락 역할은 400 이다.
     */
    @PutMapping("/user/memberships/{userId}/roles/{roleCode}")
    public ResponseEntity<?> grant(
            HttpServletRequest request,
            @PathVariable("userId") String userId,
            @PathVariable("roleCode") String roleCode
    ) {
        return change(request, userId, roleCode, true);
    }

    /**
     * 세션 테넌트에서 userId 의 roleCode 를 뺀다.
     * 루트 가입자의 관리자 역할이면 409.
     */
    @DeleteMapping("/user/memberships/{userId}/roles/{roleCode}")
    public ResponseEntity<?> revoke(
            HttpServletRequest request,
            @PathVariable("userId") String userId,
            @PathVariable("roleCode") String roleCode
    ) {
        return change(request, userId, roleCode, false);
    }

    /** 세션을 확인한 뒤 붙이거나 뺀다. */
    private ResponseEntity<?> change(HttpServletRequest request, String userId, String roleCode, boolean grant) {
        CurrentSessionUser.Principal principal = currentSessionUser.principal(request).orElse(null);
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        List<String> permissions = currentSessionUser.permissions(request).orElse(null);
        if (permissions == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            boolean changed = grant
                    ? tenantRoleAssignmentService.grant(
                            principal.userId(), principal.tenantId(), permissions, userId, roleCode)
                    : tenantRoleAssignmentService.revoke(
                            principal.userId(), principal.tenantId(), permissions, userId, roleCode);
            if (changed && principal.userId().equals(UUID.fromString(userId))) {
                sessionCookieFactory.read(request).ifPresent(sessionId ->
                        authService.reissueTenantAccess(sessionId, principal.userId(), principal.tenantId()));
            }
            return ResponseEntity.noContent().build();
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (InvalidUserIdException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_USER_ID"));
        } catch (InvalidRoleException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_ROLE"));
        } catch (MembershipNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "MEMBERSHIP_NOT_FOUND"));
        } catch (RootAdminException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "ROOT_ADMIN"));
        }
    }
}

package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.SessionCookieFactory;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.HrUnavailableException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.InvalidEmployeeIdException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.InvalidUserIdException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.MembershipNotFoundException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.MissingAuthorizationException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.RootMemberException;
import com.goodlifecoder.groupware.tenant.service.TenantMembershipRemovalService.UnlinkRejectedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 고객사 관리자가 가입자를 현재 테넌트에서 뺀다.
 * 배정된 가입자는 직원 연결을 먼저 끊고, 미배정 가입자는 소속만 지운다.
 */
@RestController
public class TenantMembershipRemovalController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final CurrentSessionUser currentSessionUser;
    private final TenantMembershipRemovalService tenantMembershipRemovalService;
    private final SessionCookieFactory sessionCookieFactory;

    public TenantMembershipRemovalController(
            CurrentSessionUser currentSessionUser,
            TenantMembershipRemovalService tenantMembershipRemovalService,
            SessionCookieFactory sessionCookieFactory
    ) {
        this.currentSessionUser = currentSessionUser;
        this.tenantMembershipRemovalService = tenantMembershipRemovalService;
        this.sessionCookieFactory = sessionCookieFactory;
    }

    /**
     * 세션 테넌트에서 userId 의 소속을 지운다.
     * employeeId 가 있으면 그 직원의 user_id 해제가 성공한 뒤에 지운다.
     * 세션이 없으면 401, 권한이 없으면 403, UUID 가 아니면 400, 소속이 없으면 404, 루트면 409.
     * 뺀 계정이 호출자 자신이면 세션 쿠키를 만료시킨다.
     */
    @DeleteMapping("/user/memberships/{userId}")
    public ResponseEntity<?> remove(
            HttpServletRequest request,
            HttpServletResponse response,
            @PathVariable("userId") String userId,
            @RequestParam(name = "employeeId", required = false) Long employeeId
    ) {
        CurrentSessionUser.Principal principal = currentSessionUser.principal(request).orElse(null);
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        List<String> permissions = currentSessionUser.permissions(request).orElse(null);
        if (permissions == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (employeeId != null && !isBearer(authorization)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            tenantMembershipRemovalService.remove(
                    principal.userId(),
                    principal.tenantId(),
                    permissions,
                    userId,
                    employeeId,
                    authorization);
            if (principal.userId().equals(parse(userId))) {
                response.addHeader(HttpHeaders.SET_COOKIE, sessionCookieFactory.clear().toString());
            }
            return ResponseEntity.noContent().build();
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (InvalidUserIdException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_USER_ID"));
        } catch (InvalidEmployeeIdException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_EMPLOYEE_ID"));
        } catch (MembershipNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "MEMBERSHIP_NOT_FOUND"));
        } catch (RootMemberException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "ROOT_MEMBER"));
        } catch (MissingAuthorizationException ex) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        } catch (HrUnavailableException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("code", "HR_UNAVAILABLE"));
        } catch (UnlinkRejectedException ex) {
            return ex.response();
        }
    }

    /** Bearer 토큰이 붙어 있는 헤더만 넘긴다. */
    private static boolean isBearer(String authorization) {
        return authorization != null
                && authorization.startsWith(BEARER_PREFIX)
                && !authorization.substring(BEARER_PREFIX.length()).isBlank();
    }

    /** 성공한 뒤에만 호출한다. 서비스가 UUID 를 확인한 값이다. */
    private static UUID parse(String userId) {
        return UUID.fromString(userId);
    }
}

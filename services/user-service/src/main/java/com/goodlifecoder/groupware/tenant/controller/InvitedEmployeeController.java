package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.tenant.dto.InvitedEmployeeUserIdRequest;
import com.goodlifecoder.groupware.tenant.service.InvitedEmployeeService;
import com.goodlifecoder.groupware.tenant.service.InvitedEmployeeService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.InvitedEmployeeService.InvalidUserIdException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 초대 직원 등록. 받은 Authorization 을 hr-service 로 넘긴다.
 */
@RestController
public class InvitedEmployeeController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final CurrentSessionUser currentSessionUser;
    private final InvitedEmployeeService invitedEmployeeService;

    public InvitedEmployeeController(
            CurrentSessionUser currentSessionUser,
            InvitedEmployeeService invitedEmployeeService
    ) {
        this.currentSessionUser = currentSessionUser;
        this.invitedEmployeeService = invitedEmployeeService;
    }

    /**
     * 세션 테넌트 토큰의 user:registerInvitedEmployee 로 직원 번호에 계정을 등록한다.
     * 세션이나 Bearer 가 없으면 401, 권한이나 테넌트가 없으면 403, userId 가 아니면 400.
     */
    @PutMapping("/user/invited-members/employees/{id}/user-id")
    public ResponseEntity<?> register(
            HttpServletRequest request,
            @PathVariable("id") long employeeId,
            @RequestBody(required = false) InvitedEmployeeUserIdRequest body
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
        if (!isBearer(authorization)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            return invitedEmployeeService.register(
                    principal.tenantId(),
                    permissions,
                    employeeId,
                    body == null ? null : body.userId(),
                    authorization);
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (InvalidUserIdException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_USER_ID"));
        }
    }

    /** Bearer 토큰이 붙어 있는 헤더만 넘긴다. */
    private static boolean isBearer(String authorization) {
        return authorization != null
                && authorization.startsWith(BEARER_PREFIX)
                && !authorization.substring(BEARER_PREFIX.length()).isBlank();
    }
}

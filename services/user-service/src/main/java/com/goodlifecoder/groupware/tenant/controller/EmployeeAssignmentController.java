package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.tenant.dto.InvitedEmployeeUserIdRequest;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.EmployeeNotFoundException;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.HrRejectedException;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.HrUnavailableException;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.InvalidEmployeeIdException;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.InvalidUserIdException;
import com.goodlifecoder.groupware.tenant.service.EmployeeAssignmentService.MembershipNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 직원 배정과 배정 취소. 받은 Authorization 을 인사 서비스로 넘기고 직원 역할을 맞춘다.
 */
@RestController
public class EmployeeAssignmentController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final CurrentSessionUser currentSessionUser;
    private final EmployeeAssignmentService employeeAssignmentService;

    public EmployeeAssignmentController(
            CurrentSessionUser currentSessionUser,
            EmployeeAssignmentService employeeAssignmentService
    ) {
        this.currentSessionUser = currentSessionUser;
        this.employeeAssignmentService = employeeAssignmentService;
    }

    /**
     * 세션 회사의 직원에 계정을 연결하고 직원 역할을 붙인다.
     * 세션이나 Bearer 가 없으면 401, 권한이 없으면 403, userId 가 아니면 400.
     */
    @PutMapping("/user/employees/{id}/user-id")
    public ResponseEntity<?> assign(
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
            return employeeAssignmentService.assign(
                    principal.userId(),
                    principal.tenantId(),
                    permissions,
                    employeeId,
                    body == null ? null : body.userId(),
                    authorization);
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (InvalidUserIdException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_USER_ID"));
        } catch (InvalidEmployeeIdException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_EMPLOYEE_ID"));
        } catch (MembershipNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "MEMBERSHIP_NOT_FOUND"));
        } catch (EmployeeNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "EMPLOYEE_NOT_FOUND"));
        } catch (HrUnavailableException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("code", "HR_UNAVAILABLE"));
        } catch (HrRejectedException ex) {
            return ex.response();
        }
    }

    /**
     * 세션 회사 직원의 계정 연결을 끊고 직원 역할을 지운다.
     * 세션이나 Bearer 가 없으면 401, 권한이 없으면 403.
     */
    @DeleteMapping("/user/employees/{id}/user-id")
    public ResponseEntity<?> unassign(HttpServletRequest request, @PathVariable("id") long employeeId) {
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
            return employeeAssignmentService.unassign(
                    principal.userId(), principal.tenantId(), permissions, employeeId, authorization);
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (InvalidEmployeeIdException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_EMPLOYEE_ID"));
        } catch (EmployeeNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "EMPLOYEE_NOT_FOUND"));
        } catch (HrUnavailableException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("code", "HR_UNAVAILABLE"));
        } catch (HrRejectedException ex) {
            return ex.response();
        }
    }

    /** Bearer 토큰이 붙어 있는 헤더만 넘긴다. */
    private static boolean isBearer(String authorization) {
        return authorization != null
                && authorization.startsWith(BEARER_PREFIX)
                && !authorization.substring(BEARER_PREFIX.length()).isBlank();
    }
}

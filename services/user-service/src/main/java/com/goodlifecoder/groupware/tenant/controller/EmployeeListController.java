package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.tenant.service.EmployeeListService;
import com.goodlifecoder.groupware.tenant.service.EmployeeListService.ForbiddenException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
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

    public EmployeeListController(CurrentSessionUser currentSessionUser, EmployeeListService employeeListService) {
        this.currentSessionUser = currentSessionUser;
        this.employeeListService = employeeListService;
    }

    /**
     * 세션 회사의 직원을 200명씩 돌려준다.
     * 세션이나 Bearer 가 없으면 401, 권한이 없으면 403.
     */
    @GetMapping("/user/employees")
    public ResponseEntity<?> list(
            HttpServletRequest request,
            @RequestParam(name = "page", defaultValue = "0") int page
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
            return employeeListService.list(
                    principal.userId(), principal.tenantId(), permissions, authorization, page);
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        }
    }

    /** Bearer 토큰이 붙어 있는 헤더만 넘긴다. */
    private static boolean isBearer(String authorization) {
        return authorization != null
                && authorization.startsWith(BEARER_PREFIX)
                && !authorization.substring(BEARER_PREFIX.length()).isBlank();
    }
}

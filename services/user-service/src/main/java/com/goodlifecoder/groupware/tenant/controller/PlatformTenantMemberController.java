package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.tenant.dto.PlatformTenantMemberRequest;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.AccountDisabledException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.AccountNotFoundException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.AlreadyMemberException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.ForbiddenException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.InvalidRequestException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.TenantNotFoundException;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantMemberService.TenantSuspendedException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 본사가 테넌트에 가입자를 넣는다. 본사 세션과 user:createTenantMembership 이 있어야 한다.
 *
 * @author 조휘재
 * 작성일: 2026-12-08
 */
@RestController
public class PlatformTenantMemberController {

    private final CurrentSessionUser currentSessionUser;
    private final PlatformTenantMemberService platformTenantMemberService;

    public PlatformTenantMemberController(
            CurrentSessionUser currentSessionUser,
            PlatformTenantMemberService platformTenantMemberService
    ) {
        this.currentSessionUser = currentSessionUser;
        this.platformTenantMemberService = platformTenantMemberService;
    }

    /**
     * 주소 이름의 테넌트에 로그인 이메일의 소속을 만든다.
     * 세션이 없으면 401, 권한이 없으면 403.
     * 형식 오류는 400, 테넌트나 계정이 없으면 404, 막힌 테넌트와 이미 있는 소속과 멈춘 계정은 409.
     */
    @PostMapping("/platform/tenants/{slug}/members")
    public ResponseEntity<Map<String, String>> add(
            HttpServletRequest httpRequest,
            @PathVariable String slug,
            @RequestBody PlatformTenantMemberRequest request
    ) {
        if (currentSessionUser.principal(httpRequest).isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        List<String> permissions = currentSessionUser.permissions(httpRequest).orElse(null);
        if (permissions == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (request == null) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
        }
        try {
            platformTenantMemberService.add(permissions, slug, request.email());
            return ResponseEntity.status(HttpStatus.CREATED).build();
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (InvalidRequestException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
        } catch (TenantNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "TENANT_NOT_FOUND"));
        } catch (AccountNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "ACCOUNT_NOT_FOUND"));
        } catch (TenantSuspendedException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "TENANT_SUSPENDED"));
        } catch (AccountDisabledException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "ACCOUNT_DISABLED"));
        } catch (AlreadyMemberException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "ALREADY_MEMBER"));
        }
    }
}

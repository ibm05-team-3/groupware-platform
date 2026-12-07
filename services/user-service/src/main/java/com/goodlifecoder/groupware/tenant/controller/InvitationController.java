package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.tenant.dto.InvitationAcceptRequest;
import com.goodlifecoder.groupware.tenant.dto.InvitationCreateRequest;
import com.goodlifecoder.groupware.tenant.dto.InvitationResponse;
import com.goodlifecoder.groupware.tenant.dto.TenantResponse;
import com.goodlifecoder.groupware.tenant.service.InvitationService;
import com.goodlifecoder.groupware.tenant.service.InvitationService.AlreadyMemberException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.EmailMismatchException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InactiveTenantException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvalidInvitationException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvalidInvitationTokenException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvitationMailException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvitationNotFoundException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.MailDisabledException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.MissingAccountException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvitationForbiddenException;
import com.goodlifecoder.groupware.tenant.service.InvitedEmployeeService.EmployeeLinkException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 직원 초대 저장과 수락.
 */
@RestController
@RequiredArgsConstructor
public class InvitationController {

    private final CurrentSessionUser currentSessionUser;
    private final InvitationService invitationService;

    /**
     * 세션 테넌트 토큰의 user:createInvitation 으로 초대를 만든다.
     * 세션이 없으면 401, 권한이 없으면 403, 형식이 아니면 400, 메일을 못 보내면 503.
     */
    @PostMapping("/user/invitations")
    public ResponseEntity<?> create(
            HttpServletRequest request,
            @RequestBody(required = false) InvitationCreateRequest body
    ) {
        CurrentSessionUser.Principal principal = currentSessionUser.principal(request).orElse(null);
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        List<String> permissions = currentSessionUser.permissions(request).orElse(null);
        if (permissions == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (body == null) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
        }
        try {
            InvitationResponse created = invitationService.invite(
                    principal.userId(), principal.tenantId(), permissions, body.email(), body.employeeId());
            return ResponseEntity.status(HttpStatus.CREATED).body(created);
        } catch (InvalidInvitationException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
        } catch (InvitationForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (MailDisabledException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("code", "MAIL_DISABLED"));
        } catch (InvitationMailException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("code", "MAIL_SEND_FAILED"));
        }
    }

    /**
     * 세션 테넌트의 수락 전 초대를 돌려준다.
     * 세션이 없으면 401, 권한이 없으면 403. 초대가 없으면 빈 목록이다.
     */
    @GetMapping("/user/invitations")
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
            return ResponseEntity.ok(invitationService.list(principal.userId(), principal.tenantId(), permissions));
        } catch (InvitationForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        }
    }

    /**
     * 세션 테넌트의 대기 초대를 메일 주소로 지운다.
     * 세션이 없으면 401, 권한이 없으면 403, 메일이 아니면 400, 대기가 없으면 404.
     */
    @DeleteMapping("/user/invitations")
    public ResponseEntity<?> cancel(
            HttpServletRequest request,
            @RequestParam(name = "email", required = false) String email
    ) {
        CurrentSessionUser.Principal principal = currentSessionUser.principal(request).orElse(null);
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        List<String> permissions = currentSessionUser.permissions(request).orElse(null);
        if (permissions == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            invitationService.cancel(principal.userId(), principal.tenantId(), permissions, email);
            return ResponseEntity.noContent().build();
        } catch (InvalidInvitationException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
        } catch (InvitationForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (InvitationNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "INVITATION_NOT_FOUND"));
        }
    }

    /**
     * 로그인된 계정이 초대 토큰으로 멤버십을 받는다.
     * 세션이 없으면 401, 토큰이 없으면 400, 이메일이 다르면 403, 이미 소속이면 409.
     * 지정 직원 연결이 실패하면 503 이고 초대는 남는다.
     */
    @PostMapping("/user/invitations/accept")
    public ResponseEntity<?> accept(
            HttpServletRequest request,
            @RequestBody(required = false) InvitationAcceptRequest body
    ) {
        CurrentSessionUser.Principal principal = currentSessionUser.principal(request).orElse(null);
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (body == null) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
        }
        try {
            TenantResponse tenant = invitationService.accept(principal.userId(), body.token());
            return ResponseEntity.ok(tenant);
        } catch (InvalidInvitationException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
        } catch (InvalidInvitationTokenException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_TOKEN"));
        } catch (MissingAccountException ex) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        } catch (EmailMismatchException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "EMAIL_MISMATCH"));
        } catch (AlreadyMemberException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "ALREADY_MEMBER"));
        } catch (InactiveTenantException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "TENANT_SUSPENDED"));
        } catch (EmployeeLinkException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("code", ex.code()));
        }
    }
}

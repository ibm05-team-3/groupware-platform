package com.goodlifecoder.groupware.security.controller;

import com.goodlifecoder.groupware.security.dto.PlatformRoleChangeRequest;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.service.PlatformRoleService;
import com.goodlifecoder.groupware.security.service.PlatformRoleService.AssignmentNotFoundException;
import com.goodlifecoder.groupware.security.service.PlatformRoleService.ForbiddenException;
import com.goodlifecoder.groupware.security.service.PlatformRoleService.InvalidRoleException;
import com.goodlifecoder.groupware.security.service.PlatformRoleService.InvalidUserIdException;
import com.goodlifecoder.groupware.security.service.PlatformRoleService.OwnAdminException;
import com.goodlifecoder.groupware.security.service.PlatformRoleService.UserNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 본사 관리자가 본사 직원에게 본사 역할을 붙이거나, 다른 코드로 바꾸거나, 뺀다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
@RestController
public class PlatformRoleController {

    private final CurrentSessionUser currentSessionUser;
    private final PlatformRoleService platformRoleService;

    public PlatformRoleController(CurrentSessionUser currentSessionUser, PlatformRoleService platformRoleService) {
        this.currentSessionUser = currentSessionUser;
        this.platformRoleService = platformRoleService;
    }

    /**
     * 직원에게 본사 역할을 붙인다.
     * 세션이 없으면 401, 권한이 없으면 403, 코드나 UUID 가 아니면 400, 활성 회원이 없으면 404.
     */
    @PostMapping("/platform/members/{userId}/roles/{roleCode}")
    public ResponseEntity<?> grant(
            HttpServletRequest request,
            @PathVariable("userId") String userId,
            @PathVariable("roleCode") String roleCode
    ) {
        return act(request, (callerId, permissions) -> {
            platformRoleService.grant(callerId, permissions, userId, roleCode);
            return ResponseEntity.noContent().build();
        });
    }

    /** 직원에게 붙은 본사 역할을 다른 코드로 바꾼다. 없으면 404, 자기 관리자 역할이면 409. */
    @PutMapping("/platform/members/{userId}/roles/{roleCode}")
    public ResponseEntity<?> replace(
            HttpServletRequest request,
            @PathVariable("userId") String userId,
            @PathVariable("roleCode") String roleCode,
            @RequestBody PlatformRoleChangeRequest body
    ) {
        if (body == null) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_ROLE"));
        }
        return act(request, (callerId, permissions) -> {
            platformRoleService.replace(callerId, permissions, userId, roleCode, body.roleCode());
            return ResponseEntity.noContent().build();
        });
    }

    /** 직원의 본사 역할을 뺀다. 자기 관리자 역할이면 409. */
    @DeleteMapping("/platform/members/{userId}/roles/{roleCode}")
    public ResponseEntity<?> revoke(
            HttpServletRequest request,
            @PathVariable("userId") String userId,
            @PathVariable("roleCode") String roleCode
    ) {
        return act(request, (callerId, permissions) -> {
            platformRoleService.revoke(callerId, permissions, userId, roleCode);
            return ResponseEntity.noContent().build();
        });
    }

    /** 세션을 확인한 뒤 붙이거나 바꾸거나 뺀다. */
    private ResponseEntity<?> act(HttpServletRequest request, Assignment assignment) {
        CurrentSessionUser.Principal principal = currentSessionUser.principal(request).orElse(null);
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        List<String> permissions = currentSessionUser.permissions(request).orElse(null);
        if (permissions == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            return assignment.run(principal.userId(), permissions);
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (InvalidUserIdException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_USER_ID"));
        } catch (InvalidRoleException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_ROLE"));
        } catch (UserNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "USER_NOT_FOUND"));
        } catch (AssignmentNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "ASSIGNMENT_NOT_FOUND"));
        } catch (OwnAdminException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "OWN_ADMIN"));
        }
    }

    /** 세션 회원과 권한으로 배정을 수행한다. */
    @FunctionalInterface
    private interface Assignment {
        ResponseEntity<?> run(UUID callerId, List<String> permissions);
    }
}

package com.goodlifecoder.groupware.security.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.service.PlatformUserService;
import com.goodlifecoder.groupware.security.service.PlatformUserService.ForbiddenException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 본사 사용자 목록. 본사 세션과 user:listMembers 가 있어야 한다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
@RestController
public class PlatformUserController {

    private final CurrentSessionUser currentSessionUser;
    private final PlatformUserService platformUserService;

    public PlatformUserController(CurrentSessionUser currentSessionUser, PlatformUserService platformUserService) {
        this.currentSessionUser = currentSessionUser;
        this.platformUserService = platformUserService;
    }

    /**
     * 활성 사용자와 탈퇴 사용자. 확인 전 가입은 넣지 않는다.
     * 세션이 없으면 401, 권한이 없으면 403. 사용자가 없으면 빈 목록이다.
     */
    @GetMapping("/platform/users")
    public ResponseEntity<?> list(HttpServletRequest request) {
        if (currentSessionUser.principal(request).isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        List<String> permissions = currentSessionUser.permissions(request).orElse(null);
        if (permissions == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            return ResponseEntity.ok(platformUserService.list(permissions));
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        }
    }
}

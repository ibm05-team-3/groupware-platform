package com.goodlifecoder.groupware.security.controller;

import com.goodlifecoder.groupware.security.dto.PlatformTestAccountRequestDTO;
import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.service.PlatformTestAccountService;
import com.goodlifecoder.groupware.security.service.PlatformTestAccountService.ForbiddenException;
import com.goodlifecoder.groupware.security.service.SignupService.EmailAlreadyUsedException;
import com.goodlifecoder.groupware.security.service.SignupService.InvalidSignupException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 본사 테스트 계정. 본사 세션과 user:createTestAccount 가 있어야 한다.
 *
 * @author 조휘재
 * 작성일: 2026-11-23
 */
@RestController
@RequiredArgsConstructor
public class PlatformTestAccountController {

    private final CurrentSessionUser currentSessionUser;
    private final PlatformTestAccountService platformTestAccountService;

    /**
     * 확인 메일 없이 활성 계정을 만든다.
     * 세션이 없으면 401, 권한이 없으면 403, 형식 오류는 400, 이미 쓴 이메일은 409.
     */
    @PostMapping("/platform/test-accounts")
    public ResponseEntity<Map<String, String>> create(
            HttpServletRequest httpRequest,
            @RequestBody PlatformTestAccountRequestDTO request) {
        if (currentSessionUser.principal(httpRequest).isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        List<String> permissions = currentSessionUser.permissions(httpRequest).orElse(null);
        if (permissions == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            platformTestAccountService.create(permissions, request.email(), request.password());
            return ResponseEntity.status(HttpStatus.CREATED).build();
        } catch (ForbiddenException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "FORBIDDEN"));
        } catch (InvalidSignupException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
        } catch (EmailAlreadyUsedException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "EMAIL_TAKEN"));
        }
    }
}

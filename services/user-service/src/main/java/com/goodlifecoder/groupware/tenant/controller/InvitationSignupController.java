package com.goodlifecoder.groupware.tenant.controller;

import com.goodlifecoder.groupware.security.dto.SessionResponseDTO;
import com.goodlifecoder.groupware.security.http.SessionCookieFactory;
import com.goodlifecoder.groupware.security.service.SignupService.EmailAlreadyUsedException;
import com.goodlifecoder.groupware.tenant.dto.InvitationEmailResponse;
import com.goodlifecoder.groupware.tenant.dto.InvitationSignupRequest;
import com.goodlifecoder.groupware.tenant.service.InvitationSignupService;
import com.goodlifecoder.groupware.tenant.service.InvitationSignupService.AccountSession;
import com.goodlifecoder.groupware.tenant.service.InvitationSignupService.InvitationLookup;
import com.goodlifecoder.groupware.tenant.service.InvitationSignupService.InvalidInvitationTokenException;
import com.goodlifecoder.groupware.tenant.service.InvitationSignupService.InvalidSignupException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 초대 링크 가입. 확인 메일은 보내지 않고, 끝나면 계정 세션이다.
 * 수락과 직원 연결은 하지 않는다.
 *
 * @author 조휘재
 * 작성일: 2026-12-01
 */
@RestController
@RequiredArgsConstructor
public class InvitationSignupController {

    private final InvitationSignupService invitationSignupService;
    private final SessionCookieFactory sessionCookieFactory;

    /** 초대 이메일과 활성 계정 여부를 돌려준다. 계정을 만들지 않는다. */
    @GetMapping("/user/invitations/signup")
    public ResponseEntity<?> email(@RequestParam(name = "token", required = false) String token) {
        try {
            InvitationLookup lookup = invitationSignupService.email(token);
            return ResponseEntity.ok(new InvitationEmailResponse(lookup.email(), lookup.registered()));
        } catch (InvalidSignupException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
        } catch (InvalidInvitationTokenException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_TOKEN"));
        }
    }

    /** 비밀번호로 계정을 만들고 계정 세션 쿠키를 심는다. 초대 행은 남긴다. */
    @PostMapping("/user/invitations/signup")
    public ResponseEntity<?> signup(
            @RequestBody(required = false) InvitationSignupRequest request,
            HttpServletRequest httpRequest
    ) {
        String token = request == null ? null : request.token();
        String password = request == null ? null : request.password();
        try {
            AccountSession session = invitationSignupService.signup(
                    token, password, sessionCookieFactory.read(httpRequest).orElse(null));
            return ResponseEntity.status(HttpStatus.CREATED)
                    .header(HttpHeaders.SET_COOKIE, sessionCookieFactory.write(session.sessionId()).toString())
                    .body(new SessionResponseDTO(true, session.userId()));
        } catch (InvalidSignupException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
        } catch (InvalidInvitationTokenException ex) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_TOKEN"));
        } catch (EmailAlreadyUsedException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "EMAIL_TAKEN"));
        }
    }
}

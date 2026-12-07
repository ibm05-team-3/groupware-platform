package com.goodlifecoder.groupware.user.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.SessionCookieFactory;
import com.goodlifecoder.groupware.security.service.PasswordResetService;
import com.goodlifecoder.groupware.security.service.PasswordResetService.InvalidPasswordResetException;
import com.goodlifecoder.groupware.security.service.PasswordResetService.MailDisabledException;
import com.goodlifecoder.groupware.security.service.PasswordResetService.MailSendException;
import com.goodlifecoder.groupware.security.service.PasswordResetService.TooManyRequestsException;
import com.goodlifecoder.groupware.user.dto.AccountEmailConfirmRequest;
import com.goodlifecoder.groupware.user.dto.AccountEmailRequest;
import com.goodlifecoder.groupware.user.dto.AccountProfileResponse;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import com.goodlifecoder.groupware.user.service.AccountEmailService;
import com.goodlifecoder.groupware.user.service.AccountEmailService.EmailAlreadyUsedException;
import com.goodlifecoder.groupware.user.service.AccountEmailService.InvalidCodeException;
import com.goodlifecoder.groupware.user.service.AccountEmailService.InvalidEmailException;
import com.goodlifecoder.groupware.user.service.AccountEmailService.SameEmailException;
import com.goodlifecoder.groupware.user.service.AccountSocialService;
import com.goodlifecoder.groupware.user.service.AccountSocialService.InvalidProviderException;
import com.goodlifecoder.groupware.user.service.AccountSocialService.LastLoginException;
import com.goodlifecoder.groupware.user.service.AccountSocialService.NotLinkedException;
import com.goodlifecoder.groupware.user.service.AccountWithdrawalService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 로그인 회원의 계정. 이메일 변경, 비밀번호 재설정 메일, 소셜 연결 해제, 탈퇴.
 *
 * @author 조휘재
 * 작성일: 2026-11-23
 */
@RestController
@RequiredArgsConstructor
public class AccountController {

    private final CurrentSessionUser currentSessionUser;
    private final UserRepository userRepository;
    private final AccountWithdrawalService accountWithdrawalService;
    private final AccountEmailService accountEmailService;
    private final AccountSocialService accountSocialService;
    private final PasswordResetService passwordResetService;
    private final SessionCookieFactory sessionCookieFactory;

    /** 로그인 이메일과 소셜 연결. 이메일이 없으면 email 은 null. 세션이 없으면 401. */
    @GetMapping("/user/account")
    public ResponseEntity<?> profile(HttpServletRequest request) {
        return withUser(request, user -> {
            AccountSocialService.SocialLinks links = accountSocialService.links(user);
            return ResponseEntity.ok(new AccountProfileResponse(
                    accountEmailService.currentEmail(user),
                    accountSocialService.hasPassword(user),
                    links.google(),
                    links.naver()));
        });
    }

    /** 새 이메일로 확인 코드를 보낸다. 형식 오류는 400, 이미 쓴 이메일은 409, 메일 실패는 503. */
    @PostMapping("/user/account/email/verification")
    public ResponseEntity<?> sendEmailCode(
            @RequestBody AccountEmailRequest body, HttpServletRequest request) {
        return withUser(request, user -> {
            try {
                accountEmailService.sendCode(user, body.email(), clientIp(request));
                return ResponseEntity.noContent().build();
            } catch (InvalidEmailException | SameEmailException ex) {
                return ResponseEntity.badRequest().body(Map.of("code", ex instanceof SameEmailException ? "SAME_EMAIL" : "INVALID_REQUEST"));
            } catch (EmailAlreadyUsedException ex) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "EMAIL_TAKEN"));
            } catch (AccountEmailService.MailDisabledException ex) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("code", "MAIL_DISABLED"));
            } catch (AccountEmailService.MailSendException ex) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("code", "MAIL_SEND_FAILED"));
            } catch (AccountEmailService.TooManyRequestsException ex) {
                return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("code", "TOO_MANY_REQUESTS"));
            }
        });
    }

    /** 확인 코드로 로그인 이메일을 바꾼다. 코드가 틀리면 400, 이미 쓴 이메일은 409. */
    @PostMapping("/user/account/email")
    public ResponseEntity<?> confirmEmail(
            @RequestBody AccountEmailConfirmRequest body, HttpServletRequest request) {
        return withUser(request, user -> {
            try {
                accountEmailService.confirm(user, body.email(), body.code());
                return ResponseEntity.noContent().build();
            } catch (InvalidEmailException | SameEmailException ex) {
                return ResponseEntity.badRequest().body(Map.of("code", ex instanceof SameEmailException ? "SAME_EMAIL" : "INVALID_REQUEST"));
            } catch (InvalidCodeException ex) {
                return ResponseEntity.badRequest().body(Map.of("code", "INVALID_TOKEN"));
            } catch (EmailAlreadyUsedException ex) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "EMAIL_TAKEN"));
            } catch (AccountEmailService.TooManyAttemptsException ex) {
                return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("code", "TOO_MANY_ATTEMPTS"));
            }
        });
    }

    /** 등록된 이메일로 비밀번호 재설정 메일을 예약한다. 이메일이 없으면 400. */
    @PostMapping("/user/account/password-reset")
    public ResponseEntity<?> requestPasswordReset(HttpServletRequest request) {
        return withUser(request, user -> {
            try {
                passwordResetService.requestForAccount(user, clientIp(request));
                return ResponseEntity.noContent().build();
            } catch (InvalidPasswordResetException ex) {
                return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
            } catch (MailDisabledException ex) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("code", "MAIL_DISABLED"));
            } catch (MailSendException ex) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("code", "MAIL_SEND_FAILED"));
            } catch (TooManyRequestsException ex) {
                return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("code", "TOO_MANY_REQUESTS"));
            }
        });
    }

    /** 구글 또는 네이버 연결을 끊는다. 마지막 로그인 방법이면 409. */
    @DeleteMapping("/user/account/social/{provider}")
    public ResponseEntity<?> unlinkSocial(@PathVariable String provider, HttpServletRequest request) {
        return withUser(request, user -> {
            try {
                accountSocialService.unlink(user, provider);
                return ResponseEntity.noContent().build();
            } catch (InvalidProviderException ex) {
                return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
            } catch (NotLinkedException ex) {
                return ResponseEntity.badRequest().body(Map.of("code", "NOT_LINKED"));
            } catch (LastLoginException ex) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "LAST_LOGIN"));
            }
        });
    }

    /** 계정을 탈퇴시키고 현재 세션 쿠키를 만료시킨다. */
    @PostMapping("/user/account/withdraw")
    public ResponseEntity<Void> withdraw(HttpServletRequest request, HttpServletResponse response) {
        return currentSessionUser.id(request)
                .flatMap(userRepository::findById)
                .map(user -> {
                    accountWithdrawalService.withdraw(user, sessionCookieFactory.read(request).orElse(null));
                    response.addHeader(HttpHeaders.SET_COOKIE, sessionCookieFactory.clear().toString());
                    return ResponseEntity.noContent().<Void>build();
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
    }

    /** 활성 회원만 넘긴다. 세션이 없거나 탈퇴한 회원이면 401. */
    private ResponseEntity<?> withUser(HttpServletRequest request, Function<UserEntity, ResponseEntity<?>> action) {
        return currentSessionUser.id(request)
                .flatMap(userRepository::findById)
                .filter(UserEntity::isEnabled)
                .map(action)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
    }

    /** 횟수 제한용 IP. 게이트웨이를 거치면 X-Forwarded-For 첫 값이다. */
    static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].strip();
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? "unknown" : remote;
    }
}

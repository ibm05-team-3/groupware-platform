package com.goodlifecoder.groupware.user.controller;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import com.goodlifecoder.groupware.security.http.SessionCookieFactory;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import com.goodlifecoder.groupware.user.service.AccountWithdrawalService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 로그인 회원의 탈퇴.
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
    private final SessionCookieFactory sessionCookieFactory;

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
}

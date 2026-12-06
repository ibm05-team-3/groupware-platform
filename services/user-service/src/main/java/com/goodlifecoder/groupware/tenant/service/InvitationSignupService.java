package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.security.service.AuthService;
import com.goodlifecoder.groupware.security.service.SignupAccountWriter;
import com.goodlifecoder.groupware.security.service.SignupService;
import com.goodlifecoder.groupware.tenant.entity.InvitationEntity;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 초대 링크 가입. 이메일은 초대 행에서 가져오고 확인 메일은 보내지 않는다.
 * 계정 세션만 연다. 멤버십과 초대 행은 그대로 둔다.
 *
 * @author 조휘재
 * 작성일: 2026-12-01
 */
@Service
@RequiredArgsConstructor
public class InvitationSignupService {

    private final InvitationTokens invitationTokens;
    private final UserRepository users;
    private final SignupAccountWriter accounts;
    private final PasswordEncoder passwordEncoder;
    private final AuthService authService;

    /** 초대 이메일과 활성 계정 여부를 보여 준다. 계정을 만들지 않는다. */
    @Transactional
    public InvitationLookup email(String rawToken) {
        String email = SignupService.normalizeEmail(invitation(rawToken).getEmail());
        if (email.isBlank()) {
            throw new InvalidInvitationTokenException();
        }
        boolean registered = users.findByEmail(email).map(UserEntity::isEnabled).orElse(false);
        return new InvitationLookup(email, registered);
    }

    /**
     * 초대 이메일로 활성 계정을 만들고 계정 세션을 연다.
     * 이미 그 이메일의 계정이 있으면 세션을 열지 않는다.
     */
    @Transactional
    public AccountSession signup(String rawToken, String password, String previousSessionId) {
        if (password == null || password.isBlank()) {
            throw new InvalidSignupException();
        }
        String email = SignupService.normalizeEmail(invitation(rawToken).getEmail());
        if (email.isBlank()) {
            throw new InvalidInvitationTokenException();
        }
        accounts.create(email, passwordEncoder.encode(password));
        UserEntity user = users.findByEmail(email).orElseThrow(InvalidInvitationTokenException::new);
        String sessionId = authService.openSession(user.getId().toString(), previousSessionId);
        return new AccountSession(sessionId, user.getId().toString());
    }

    /** 수락 토큰으로 초대를 찾는다. 없거나 비어 있으면 거절한다. */
    private InvitationEntity invitation(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new InvalidSignupException();
        }
        return invitationTokens.findUsable(rawToken.trim())
                .orElseThrow(InvalidInvitationTokenException::new);
    }

    /** 열린 계정 세션. */
    public record AccountSession(String sessionId, String userId) {
    }

    /** 초대 이메일과 활성 계정 여부. */
    public record InvitationLookup(String email, boolean registered) {
    }

    /** 토큰이나 비밀번호가 비어 있다. */
    public static class InvalidSignupException extends RuntimeException {
    }

    /** 초대 토큰이 없거나 이미 수락한 초대다. */
    public static class InvalidInvitationTokenException extends RuntimeException {
    }
}

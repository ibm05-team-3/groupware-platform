package com.goodlifecoder.groupware.user.service;

import com.goodlifecoder.groupware.common.config.MailProperties;
import com.goodlifecoder.groupware.security.dao.PendingSignupStore;
import com.goodlifecoder.groupware.security.dao.SignupEmailCodeStore;
import com.goodlifecoder.groupware.security.dao.SignupEmailCodeStore.Flow;
import com.goodlifecoder.groupware.security.dao.SignupEmailCodeStore.Status;
import com.goodlifecoder.groupware.security.mail.AccountEmailMailSender;
import com.goodlifecoder.groupware.security.service.AccountEmailRateLimiter;
import com.goodlifecoder.groupware.security.service.SignupService;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 로그인 이메일을 바꾼다.
 * 메일이 꺼져 있으면 확인 코드를 보내지 않는다. 코드는 새 주소로만 가고, 맞을 때만 저장한다.
 * 확인 코드는 10분이다. 5번 틀리면 다시 보낼 때까지 확인을 거절한다. 재발송은 60초에 한 번이다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountEmailService {

    private final UserRepository userRepository;
    private final MailProperties mailProperties;
    private final SignupEmailCodeStore signupEmailCodeStore;
    private final AccountEmailMailSender accountEmailMailSender;
    private final AccountEmailRateLimiter accountEmailRateLimiter;
    private final PendingSignupStore pendingSignups;

    /** 저장된 로그인 이메일. 없으면 null. */
    public String currentEmail(UserEntity user) {
        String email = SignupService.normalizeEmail(user.getEmail());
        return email.isEmpty() ? null : email;
    }

    /** 새 주소로 확인 코드를 보낸다. 지금 주소와 같거나 다른 회원이 쓰면 보내지 않는다. */
    public void sendCode(UserEntity user, String email, String clientIp) {
        String normalized = requireNewEmail(user, email);
        if (!mailProperties.enabled()) {
            throw new MailDisabledException();
        }
        if (signupEmailCodeStore.coolingDown(Flow.ACCOUNT, normalized)) {
            throw new TooManyRequestsException();
        }
        if (!accountEmailRateLimiter.allow(normalized, clientIp)) {
            throw new TooManyRequestsException();
        }
        String code = signupEmailCodeStore.issue(Flow.ACCOUNT, normalized);
        try {
            accountEmailMailSender.send(normalized, code);
        } catch (RuntimeException ex) {
            signupEmailCodeStore.revoke(Flow.ACCOUNT, normalized);
            log.warn("이메일 변경 확인 메일 발송 실패. to={}", normalized);
            throw new MailSendException();
        }
        signupEmailCodeStore.rememberSend(Flow.ACCOUNT, normalized);
    }

    /** 코드가 맞으면 로그인 이메일을 바꾼다. 틀리거나 이미 쓴 주소면 저장하지 않는다. */
    @Transactional
    public void confirm(UserEntity user, String email, String code) {
        String normalized = requireNewEmail(user, email);
        String submitted = code == null ? "" : code.trim();
        Status status = signupEmailCodeStore.check(Flow.ACCOUNT, normalized, submitted);
        if (status == Status.EXHAUSTED) {
            throw new TooManyAttemptsException();
        }
        if (status != Status.MATCH) {
            throw new InvalidCodeException();
        }
        if (taken(user, normalized)) {
            throw new EmailAlreadyUsedException();
        }
        user.changeEmail(normalized);
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw new EmailAlreadyUsedException();
        }
    }

    /** 형식이 맞고, 지금 주소가 아니며, 다른 회원이나 대기 가입이 없을 때만 새 주소를 돌려준다. */
    private String requireNewEmail(UserEntity user, String email) {
        String normalized = SignupService.normalizeEmail(email);
        if (!isEmail(normalized)) {
            throw new InvalidEmailException();
        }
        if (normalized.equals(SignupService.normalizeEmail(user.getEmail()))) {
            throw new SameEmailException();
        }
        if (taken(user, normalized)) {
            throw new EmailAlreadyUsedException();
        }
        return normalized;
    }

    /** 다른 회원 행이나 대기 가입이 그 이메일을 쓰고 있으면 true. */
    private boolean taken(UserEntity user, String email) {
        if (pendingSignups.find(email).isPresent()) {
            return true;
        }
        return userRepository.findByEmail(email)
                .filter(other -> other.getId() == null || !other.getId().equals(user.getId()))
                .isPresent();
    }

    /** @ 와 도메인 점이 있는지만 본다. */
    private static boolean isEmail(String email) {
        int at = email.indexOf('@');
        return at > 0
                && email.indexOf('.', at + 1) > at + 1
                && !email.contains(" ")
                && !email.contains("\n")
                && !email.contains("\r");
    }

    /**
     * 이메일 형식이 아닐 때.
     *
     * @author 조휘재
     * 작성일: 2026-12-07
     */
    public static class InvalidEmailException extends RuntimeException {
    }

    /**
     * 지금 로그인 이메일과 같을 때.
     *
     * @author 조휘재
     * 작성일: 2026-12-07
     */
    public static class SameEmailException extends RuntimeException {
    }

    /**
     * 다른 회원이나 대기 가입이 그 이메일을 쓸 때.
     *
     * @author 조휘재
     * 작성일: 2026-12-07
     */
    public static class EmailAlreadyUsedException extends RuntimeException {
    }

    /**
     * 메일이 꺼져 있어 확인 코드를 보내지 않을 때.
     *
     * @author 조휘재
     * 작성일: 2026-12-07
     */
    public static class MailDisabledException extends RuntimeException {
    }

    /**
     * 확인 메일을 보내지 못했을 때.
     *
     * @author 조휘재
     * 작성일: 2026-12-07
     */
    public static class MailSendException extends RuntimeException {
    }

    /**
     * 확인 코드가 없거나 틀리거나 만료됐을 때.
     *
     * @author 조휘재
     * 작성일: 2026-12-07
     */
    public static class InvalidCodeException extends RuntimeException {
    }

    /**
     * 확인 코드를 5번 틀린 뒤.
     *
     * @author 조휘재
     * 작성일: 2026-12-07
     */
    public static class TooManyAttemptsException extends RuntimeException {
    }

    /**
     * 확인 메일이 재발송 간격이나 횟수 한도를 넘었을 때.
     *
     * @author 조휘재
     * 작성일: 2026-12-07
     */
    public static class TooManyRequestsException extends RuntimeException {
    }
}

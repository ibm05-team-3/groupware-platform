package com.goodlifecoder.groupware.user.service;

import com.goodlifecoder.groupware.user.entity.SocialProviderType;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.SocialAccountRepository;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 로그인 회원의 구글, 네이버 연결을 조회하고 해제한다.
 * 비밀번호와 다른 소셜이 모두 없으면 마지막 로그인 방법은 끊지 않는다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
@Service
@RequiredArgsConstructor
public class AccountSocialService {

    private final SocialAccountRepository socialAccountRepository;

    /** 구글과 네이버 연결 여부. */
    public record SocialLinks(boolean google, boolean naver) {
    }

    /** 그 회원의 구글, 네이버 연결. */
    public SocialLinks links(UserEntity user) {
        boolean google = false;
        boolean naver = false;
        for (SocialProviderType provider : socialAccountRepository.findProviderTypesByUserId(user.getId())) {
            if (provider == SocialProviderType.GOOGLE) {
                google = true;
            } else if (provider == SocialProviderType.NAVER) {
                naver = true;
            }
        }
        return new SocialLinks(google, naver);
    }

    /** 비어 있지 않은 비밀번호가 있으면 true. 이메일만 있는 계정은 로그인 방법으로 세지 않는다. */
    public boolean hasPassword(UserEntity user) {
        String password = user.getPassword();
        return password != null && !password.isBlank();
    }

    /** 한 제공자 연결을 지운다. 알 수 없는 제공자, 없는 연결, 마지막 로그인 방법은 지우지 않는다. */
    @Transactional
    public void unlink(UserEntity user, String providerName) {
        SocialProviderType provider = provider(providerName);
        SocialLinks linked = links(user);
        boolean targetLinked = provider == SocialProviderType.GOOGLE ? linked.google() : linked.naver();
        if (!targetLinked) {
            throw new NotLinkedException();
        }
        boolean otherLinked = provider == SocialProviderType.GOOGLE ? linked.naver() : linked.google();
        if (!hasPassword(user) && !otherLinked) {
            throw new LastLoginException();
        }
        if (socialAccountRepository.deleteByUserIdAndProvider(user.getId(), provider) == 0) {
            throw new NotLinkedException();
        }
    }

    /** google 또는 naver. 그 외는 거절한다. */
    private static SocialProviderType provider(String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidProviderException();
        }
        try {
            return SocialProviderType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new InvalidProviderException();
        }
    }

    /**
     * 구글과 네이버가 아닌 제공자일 때.
     *
     * @author 조휘재
     * 작성일: 2026-12-07
     */
    public static class InvalidProviderException extends RuntimeException {
    }

    /**
     * 그 제공자가 연결돼 있지 않을 때.
     *
     * @author 조휘재
     * 작성일: 2026-12-07
     */
    public static class NotLinkedException extends RuntimeException {
    }

    /**
     * 비밀번호와 다른 소셜이 없어 끊으면 로그인할 수 없을 때.
     *
     * @author 조휘재
     * 작성일: 2026-12-07
     */
    public static class LastLoginException extends RuntimeException {
    }
}

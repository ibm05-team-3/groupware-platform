package com.goodlifecoder.groupware.hr.common.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Optional;
import java.util.UUID;

/**
 * 로컬 고정 로그인 회원 (FixedTenantResolver 와 같은 이유: 로컬에는 로그인 화면·토큰이 없다).
 * 토큰 없이 들어온 로컬 요청을 application.yml 의 hr.user.fixed-id 회원 요청으로 간주 → 즐겨찾기 등 회원별 API 가 401 없이 동작.
 *
 * 값이 없으면 아무것도 돌려주지 않는다 (운영·테스트). 순서 지정 없음 = 토큰 리졸버(@Order(0)) 뒤 → 토큰이 있으면 항상 토큰 sub 를 쓴다.
 */
@Component
public class FixedUserResolver implements CurrentUserResolver {

    private final Optional<UUID> fixedUserId;

    public FixedUserResolver(@Value("${hr.user.fixed-id:}") String fixedUserId) {
        this.fixedUserId = StringUtils.hasText(fixedUserId) ? Optional.of(UUID.fromString(fixedUserId)) : Optional.empty();
    }

    @Override
    public Optional<UUID> resolve(HttpServletRequest request) {
        return fixedUserId;
    }
}

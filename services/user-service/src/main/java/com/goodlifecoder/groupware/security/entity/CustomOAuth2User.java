package com.goodlifecoder.groupware.security.entity;

import com.goodlifecoder.groupware.user.entity.UserEntity;
import org.jspecify.annotations.NullMarked;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.user.OAuth2User;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 소셜 로그인 주체.
 * getName 은 로컬 회원 번호이고, 제공자 속성은 권한 판단에 쓰지 않는다.
 *
 * @author 조휘재
 * 작성일: 2026-11-23
 */
@NullMarked
public class CustomOAuth2User implements OAuth2User {

    private final String sub;
    private final List<GrantedAuthority> authorities;
    private final Map<String, Object> attributes;

    /** 제공자 속성과 로컬 회원을 묶는다. */
    public CustomOAuth2User(Map<String, Object> attributes, UserEntity user) {
        this.sub = String.valueOf(user.getId());
        this.attributes = withoutEmail(attributes);
        this.authorities = List.of();
    }

    /** 로그인 주체에 남기는 프로필. 제공자 이메일은 빼 둔다. */
    private static Map<String, Object> withoutEmail(Map<String, Object> attributes) {
        if (!attributes.containsKey("email")) {
            return Map.copyOf(attributes);
        }
        Map<String, Object> kept = new HashMap<>(attributes);
        kept.remove("email");
        return Map.copyOf(kept);
    }

    /** 로컬 회원 번호. */
    @Override
    public String getName() {
        return sub;
    }

    /** 제공자가 준 프로필 속성. */
    @Override
    public Map<String, Object> getAttributes() {
        return attributes;
    }

    /** 빈 목록. 세션 토큰은 이 목록을 쓰지 않는다. */
    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }
}

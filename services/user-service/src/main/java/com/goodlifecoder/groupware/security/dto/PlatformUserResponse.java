package com.goodlifecoder.groupware.security.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 본사 사용자 목록의 한 줄. 로그인 이메일이 없으면 email 은 null 이다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
public record PlatformUserResponse(
        UUID id,
        String email,
        boolean enabled,
        OffsetDateTime createdAt
) {
}

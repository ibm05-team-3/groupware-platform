package com.goodlifecoder.groupware.tenant.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 테넌트에 소속된 로그인 계정.
 * root 는 테넌트를 만든 가입자이고, roles 는 그 테넌트에 붙은 역할 코드다.
 * createdAt 은 소속이 생긴 시각이다.
 */
public record TenantMemberResponse(
        UUID userId,
        String email,
        boolean root,
        List<String> roles,
        OffsetDateTime createdAt
) {
}

package com.goodlifecoder.groupware.tenant.dto;

import java.util.UUID;

/**
 * 테넌트에 소속된 로그인 계정.
 */
public record TenantMemberResponse(UUID userId, String email) {
}

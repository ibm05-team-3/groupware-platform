package com.goodlifecoder.groupware.tenant.dto;

import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import java.util.UUID;

/**
 * 토큰 테넌트에 있는 로그인 계정의 소속.
 */
public record TenantMembershipResponse(UUID userId, MembershipStatus status) {
}

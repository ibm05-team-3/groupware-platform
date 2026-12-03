package com.goodlifecoder.groupware.tenant.dto;

import java.util.UUID;

/**
 * 저장된 초대. 수락 토큰은 넣지 않는다.
 */
public record InvitationResponse(UUID id, String email, Long employeeId) {
}

package com.goodlifecoder.groupware.tenant.dto;

/**
 * 수락 전 초대. 직원 번호가 없으면 미배정 초대다.
 */
public record PendingInvitationResponse(String email, Long employeeId) {
}

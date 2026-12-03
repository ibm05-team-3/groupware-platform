package com.goodlifecoder.groupware.tenant.dto;

/**
 * 직원 초대 본문. employeeId 는 선택한 hr-service 직원 번호이고 비울 수 있다.
 */
public record InvitationCreateRequest(String email, Long employeeId) {
}

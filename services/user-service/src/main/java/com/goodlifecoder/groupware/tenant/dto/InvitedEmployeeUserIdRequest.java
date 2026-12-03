package com.goodlifecoder.groupware.tenant.dto;

/**
 * 초대 직원 등록 본문. userId 는 수락한 로그인 계정이다.
 */
public record InvitedEmployeeUserIdRequest(String userId) {
}

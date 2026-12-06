package com.goodlifecoder.groupware.hr.employee.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** 직원에 연결할 로그인 계정(user-service 회원 id). 초대 직원 등록·관리자 연결에서 쓴다 */
public record EmployeeUserIdRequest(
        @NotNull(message = "userId 는 필수입니다.") UUID userId
) {
}

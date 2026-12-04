package com.goodlifecoder.groupware.hr.employee.dto;

import com.goodlifecoder.groupware.hr.employee.Employee;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 직원 계정 연결·해제 결과 (초대 직원 등록, 관리자 연결·해제) */
public record EmployeeUserIdResponse(Long id, UUID userId, OffsetDateTime updatedAt) {

    public static EmployeeUserIdResponse from(Employee employee) {
        return new EmployeeUserIdResponse(employee.getId(), employee.getUserId(), employee.getUpdatedAt());
    }
}

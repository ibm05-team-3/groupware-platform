package com.goodlifecoder.groupware.approval.dto.line;

import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType;

/** 결재선 템플릿의 개별 결재자·참조자 응답 DTO. */
public record ApprovalLineStepResponse(
        ApprovalStepType stepType,
        int stepOrder,
        Long employeeId,
        String employeeName,
        String departmentName,
        String positionName
) {
    public static ApprovalLineStepResponse of(
            ApprovalStepType stepType, int stepOrder, Long employeeId, EmployeeInfo employee) {
        if (employee == null) {
            return new ApprovalLineStepResponse(stepType, stepOrder, employeeId, "(알 수 없는 직원)", null, null);
        }
        return new ApprovalLineStepResponse(
                stepType, stepOrder, employeeId, employee.name(), employee.departmentName(), employee.positionName()
        );
    }
}
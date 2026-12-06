package com.goodlifecoder.groupware.hr.appointment.dto;

import com.goodlifecoder.groupware.hr.employee.EmployeeStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 발령목록 그리드 한 줄.
 * current* = 발령 전 값: 작성중이면 지금 직원 정보, 확정이면 확정 순간의 스냅샷.
 * target*  = 발령 후 값.
 * 코드 값(직원구분 등)의 이름은 화면이 공통코드로 표시한다.
 */
public record AppointmentItemResponse(
        Long id,
        Long employeeId,
        String empNo,
        String employeeName,
        LocalDate hireDate,
        String recruitTypeCode,
        EmployeeStatus currentStatus,
        Long currentDepartmentId,
        String currentDepartmentName,
        Long currentPositionId,
        String currentPositionName,
        Long currentGradeId,
        String currentGradeName,
        Long currentJobId,
        String currentJobName,
        String currentEmploymentTypeCode,
        String currentJobFamilyCode,
        String currentWorkplaceCode,
        Long targetDepartmentId,
        String targetDepartmentName,
        Long targetPositionId,
        String targetPositionName,
        Long targetGradeId,
        String targetGradeName,
        Long targetJobId,
        String targetJobName,
        String targetEmploymentTypeCode,
        String targetJobFamilyCode,
        String targetWorkplaceCode,
        LocalDate endDate,
        LocalDate expectedEndDate,
        BigDecimal payRate,
        Boolean excludeServiceYn,
        LocalDate contractEndDate,
        String remark,
        boolean confirmed
) {
}

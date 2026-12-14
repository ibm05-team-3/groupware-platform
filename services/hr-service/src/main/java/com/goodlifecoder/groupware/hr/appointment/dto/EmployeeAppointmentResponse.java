package com.goodlifecoder.groupware.hr.appointment.dto;

import java.time.LocalDate;

/** 인사정보 '발령사항' 탭 한 줄 = 그 직원이 포함된 확정 발령 */
public record EmployeeAppointmentResponse(
        Long appointmentId,
        Long itemId,
        String docNo,
        LocalDate appointmentDate,
        String appointmentTypeCode,
        String appointmentTypeName,
        String title,
        String beforeDepartmentName,
        String targetDepartmentName,
        String targetPositionName,
        String targetGradeName,
        LocalDate endDate,
        String remark
) {
}

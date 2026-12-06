package com.goodlifecoder.groupware.hr.employee.dto;

import com.goodlifecoder.groupware.hr.employee.EmployeeHistory;
import com.goodlifecoder.groupware.hr.employee.HistoryType;

import java.time.LocalDate;
import java.time.OffsetDateTime;

public record EmployeeHistoryResponse(
        Long id,
        HistoryType historyType,
        Long beforeId,
        String beforeName,
        Long afterId,
        String afterName,
        LocalDate effectiveDate,
        Long appointmentId,
        String appointmentTypeCode,
        String appointmentTypeName,
        String memo,
        OffsetDateTime createdAt
) {
    public static EmployeeHistoryResponse from(EmployeeHistory history) {
        return new EmployeeHistoryResponse(
                history.getId(),
                history.getHistoryType(),
                history.getBeforeId(),
                history.getBeforeName(),
                history.getAfterId(),
                history.getAfterName(),
                history.getEffectiveDate(),
                history.getAppointmentId(),
                history.getAppointmentTypeCode(),
                history.getAppointmentTypeName(),
                history.getMemo(),
                history.getCreatedAt());
    }
}

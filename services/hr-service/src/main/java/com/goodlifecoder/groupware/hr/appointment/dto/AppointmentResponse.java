package com.goodlifecoder.groupware.hr.appointment.dto;

import com.goodlifecoder.groupware.hr.appointment.Appointment;
import com.goodlifecoder.groupware.hr.appointment.AppointmentKind;
import com.goodlifecoder.groupware.hr.appointment.AppointmentStatus;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** 발령등록 그리드(위쪽) 한 줄. itemCount = 총건수, confirmedKind = 확정 때 쓴 처리 방식 (확정취소 안내에 씀) */
public record AppointmentResponse(
        Long id,
        String docNo,
        LocalDate appointmentDate,
        String appointmentTypeCode,
        String appointmentTypeName,
        String title,
        AppointmentStatus status,
        OffsetDateTime confirmedAt,
        AppointmentKind confirmedKind,
        long itemCount
) {
    public static AppointmentResponse of(Appointment a, String appointmentTypeName, long itemCount) {
        return new AppointmentResponse(a.getId(), a.getDocNo(), a.getAppointmentDate(), a.getAppointmentTypeCode(),
                appointmentTypeName, a.getTitle(), a.getStatus(),
                a.getConfirmedAt(), a.getConfirmedKind(), itemCount);
    }
}

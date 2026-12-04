package com.goodlifecoder.groupware.hr.appointment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** 발령등록 그리드(위쪽) 한 행. id 가 없으면 추가(문서번호 자동), 있으면 수정. 작성중일 때만 가능 */
public record AppointmentRequest(
        Long id,
        @NotNull LocalDate appointmentDate,
        @NotBlank @Size(max = 30) String appointmentTypeCode,
        @NotBlank @Size(max = 200) String title
) {
}

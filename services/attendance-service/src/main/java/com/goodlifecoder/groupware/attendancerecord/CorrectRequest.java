package com.goodlifecoder.groupware.attendancerecord;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

/* 관리자 출퇴근 수정 요청 */
public record CorrectRequest(@NotNull OffsetDateTime clockInAt, @NotNull OffsetDateTime clockOutAt,
                             @NotBlank @Size(max = 500) String reason) {}

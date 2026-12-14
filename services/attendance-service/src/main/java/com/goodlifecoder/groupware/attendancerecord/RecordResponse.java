package com.goodlifecoder.groupware.attendancerecord;

import java.time.LocalDate;
import java.time.OffsetDateTime;

public record RecordResponse(Long id, LocalDate workDate, OffsetDateTime clockInAt,
                             OffsetDateTime clockOutAt, Status status, Integer workedMinutes) {
    public static RecordResponse from(AttendanceRecord r) {
        return new RecordResponse(r.getId(), r.getWorkDate(), r.getClockInAt(), r.getClockOutAt(),
                r.getStatus(), r.getWorkedMinutes());
    }
}

package com.goodlifecoder.groupware.calendar;

import com.goodlifecoder.groupware.attendancerecord.AttendanceRecord;
import com.goodlifecoder.groupware.attendancerecord.RecordResponse;
import com.goodlifecoder.groupware.attendancerecord.Status;
import com.goodlifecoder.groupware.holiday.CompanyHoliday;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public record DayResponse(LocalDate date, RecordResponse record, String holidayName, String leaveType,
                          String clockInAt, String clockOutAt, Status status) {
    static DayResponse of(LocalDate date, AttendanceRecord r, CompanyHoliday holiday, String leaveType) {
        return new DayResponse(date,
                r == null ? null : RecordResponse.from(r),
                holiday == null ? null : holiday.getName(),
                leaveType,
                r == null? null : hm(r.getClockInAt()),
                r ==  null ? null : hm(r.getClockOutAt()),
                r == null ? null : r.getStatus()
                );

    }
    private static  String hm(OffsetDateTime t){
        return t == null? null : t.atZoneSameInstant(ZoneId.of("Asia/seoul"))
                .format(DateTimeFormatter.ofPattern("HH:mm"));
    }
}

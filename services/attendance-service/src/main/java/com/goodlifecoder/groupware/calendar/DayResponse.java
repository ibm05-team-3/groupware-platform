package com.goodlifecoder.groupware.calendar;

import com.goodlifecoder.groupware.attendancerecord.AttendanceRecord;
import com.goodlifecoder.groupware.attendancerecord.RecordResponse;
import com.goodlifecoder.groupware.holiday.CompanyHoliday;

import java.time.LocalDate;

public record DayResponse(LocalDate date, RecordResponse record, String holidayName, String leaveType) {
    static DayResponse of(LocalDate date, AttendanceRecord r, CompanyHoliday holiday, String leaveType) {
        return new DayResponse(date,
                r == null ? null : RecordResponse.from(r),
                holiday == null ? null : holiday.getName(),
                leaveType);
    }
}

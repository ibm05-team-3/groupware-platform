package com.goodlifecoder.groupware.attendancerecord;

import com.goodlifecoder.groupware.holiday.CompanyHoliday;

import java.time.LocalDate;

public record DayResponse(LocalDate date, recordController.RecordResponse record, String holidayName, String leaveType){
     static DayResponse of(LocalDate date, AttendanceRecord r, CompanyHoliday holiday, String leaveType){
            return new DayResponse( date,
                    r == null ? null: recordController.RecordResponse.from(r),
                    holiday == null ? null : holiday.getName(),
                    leaveType);
        }
    }


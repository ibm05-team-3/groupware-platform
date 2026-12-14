package com.goodlifecoder.groupware.calendar;

import com.goodlifecoder.groupware.attendancerecord.Status;

import java.time.LocalDate;


    public record EmpDay(Long empId, String name, String departmentName, LocalDate date,
                         Status status,String clockInAt, String clockOutAt){}



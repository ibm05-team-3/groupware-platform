package com.goodlifecoder.groupware.calendar;

import java.util.List;

public record EmpMonth(Long empId, String name, String departmentId, List<DayResponse> days ){}


package com.goodlifecoder.groupware.hr.employee.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** 인사정보 '인적사항 저장' */
public record EmployeePersonalRequest(
        @Size(max = 100) String nameEn,
        @Size(max = 50) String nameHanja,
        @Size(max = 20) String extensionNo,
        @Size(max = 200) String duty,
        @Size(max = 500) String remark,
        @Pattern(regexp = "[MF]", message = "성별은 M 또는 F 입니다.") String gender,
        LocalDate birthDate,
        @Pattern(regexp = "SOLAR|LUNAR", message = "양음구분은 SOLAR 또는 LUNAR 입니다.") String calendarType,
        @Size(max = 30) String educationLevelCode,
        @Size(max = 100) String schoolDept,
        @Size(max = 100) String major,
        @Size(max = 30) String mobile,
        @Size(max = 30) String emergencyPhone,
        @Email @Size(max = 100) String email,
        @Size(max = 10) String zipCode,
        @Size(max = 255) String address,
        @Size(max = 255) String addressDetail,
        @Size(max = 255) String addressEn,
        Boolean marriedYn,
        @Size(max = 50) String nationality
) {
}

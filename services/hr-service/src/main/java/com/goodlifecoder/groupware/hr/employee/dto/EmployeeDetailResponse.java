package com.goodlifecoder.groupware.hr.employee.dto;

import com.goodlifecoder.groupware.hr.employee.Employee;
import com.goodlifecoder.groupware.hr.employee.EmployeeAssignment;
import com.goodlifecoder.groupware.hr.employee.EmployeePersonalInfo;
import com.goodlifecoder.groupware.hr.employee.EmployeeStatus;
import com.goodlifecoder.groupware.hr.employee.OrganizationNames;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** 직원 상세 (인사정보 화면). 부서·직위는 현재 주소속 */
public record EmployeeDetailResponse(
        Long id,
        String empNo,
        String name,
        String nameEn,
        String nameHanja,
        EmployeeStatus status,
        LocalDate hireDate,
        LocalDate resignDate,
        Long departmentId,
        String departmentName,
        Long positionId,
        String positionName,
        Long gradeId,
        String gradeName,
        Long jobId,
        String jobName,
        String employmentTypeCode,
        String jobFamilyCode,
        String recruitTypeCode,
        String workplaceCode,
        String extensionNo,
        String duty,
        String remark,
        String profileImageKey,
        // 인적사항 (퇴사 시 비워짐)
        String gender,
        LocalDate birthDate,
        String calendarType,
        String educationLevelCode,
        String schoolDept,
        String major,
        String mobile,
        String emergencyPhone,
        String email,
        String zipCode,
        String address,
        String addressDetail,
        String addressEn,
        Boolean marriedYn,
        String nationality,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    public static EmployeeDetailResponse of(Employee employee, EmployeeAssignment main, OrganizationNames names) {
        Long departmentId = main == null ? null : main.getDepartmentId();
        Long positionId = main == null ? null : main.getPositionId();
        EmployeePersonalInfo p = employee.getPersonalInfo();
        return new EmployeeDetailResponse(
                employee.getId(), employee.getEmpNo(), employee.getName(), employee.getNameEn(), employee.getNameHanja(),
                employee.getStatus(), employee.getHireDate(), employee.getResignDate(),
                departmentId, names.department(departmentId), positionId, names.position(positionId),
                employee.getGradeId(), names.grade(employee.getGradeId()),
                employee.getJobId(), names.job(employee.getJobId()),
                employee.getEmploymentTypeCode(), employee.getJobFamilyCode(), 
                employee.getRecruitTypeCode(), employee.getWorkplaceCode(),
                employee.getExtensionNo(), employee.getDuty(), employee.getRemark(), employee.getProfileImageKey(),
                p.getGender(), p.getBirthDate(), p.getCalendarType(), p.getEducationLevelCode(), p.getSchoolDept(),
                p.getMajor(), p.getMobile(), p.getEmergencyPhone(), p.getEmail(), p.getZipCode(), p.getAddress(),
                p.getAddressDetail(), p.getAddressEn(), p.getMarriedYn(), p.getNationality(),
                employee.getCreatedAt(), employee.getUpdatedAt());
    }

    /** 직원 본인 조회용: 인사 담당이 적는 비고는 뺀다 */
    public EmployeeDetailResponse withoutRemark() {
        return new EmployeeDetailResponse(
                id, empNo, name, nameEn, nameHanja, status, hireDate, resignDate,
                departmentId, departmentName, positionId, positionName, gradeId, gradeName, jobId, jobName,
                employmentTypeCode, jobFamilyCode, recruitTypeCode, workplaceCode, extensionNo, duty, null, profileImageKey,
                gender, birthDate, calendarType, educationLevelCode, schoolDept, major, mobile, emergencyPhone, email,
                zipCode, address, addressDetail, addressEn, marriedYn, nationality, createdAt, updatedAt);
    }
}

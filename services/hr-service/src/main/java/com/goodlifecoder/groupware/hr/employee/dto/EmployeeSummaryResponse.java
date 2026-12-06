package com.goodlifecoder.groupware.hr.employee.dto;

import com.goodlifecoder.groupware.hr.employee.Employee;
import com.goodlifecoder.groupware.hr.employee.EmployeeAssignment;
import com.goodlifecoder.groupware.hr.employee.EmployeeStatus;
import com.goodlifecoder.groupware.hr.employee.OrganizationNames;

import java.time.LocalDate;

/**
 * 직원 목록·사번 팝업 한 줄. 주소속(MAIN) 부서·직위를 보여준다.
 * 직원구분 등은 코드 값만 준다 (이름은 화면이 공통코드로 표시).
 */
public record EmployeeSummaryResponse(
        Long id,
        String empNo,
        String name,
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
        String mobile,
        String email,
        String extensionNo,
        String profileImageKey
) {
    /** mainAssignment 는 퇴사자면 null */
    public static EmployeeSummaryResponse of(Employee employee, EmployeeAssignment mainAssignment, OrganizationNames names) {
        Long departmentId = mainAssignment == null ? null : mainAssignment.getDepartmentId();
        Long positionId = mainAssignment == null ? null : mainAssignment.getPositionId();
        return new EmployeeSummaryResponse(
                employee.getId(),
                employee.getEmpNo(),
                employee.getName(),
                employee.getStatus(),
                employee.getHireDate(),
                employee.getResignDate(),
                departmentId,
                names.department(departmentId),
                positionId,
                names.position(positionId),
                employee.getGradeId(),
                names.grade(employee.getGradeId()),
                employee.getJobId(),
                names.job(employee.getJobId()),
                employee.getEmploymentTypeCode(),
                employee.getJobFamilyCode(),
                employee.getRecruitTypeCode(),
                employee.getWorkplaceCode(),
                employee.getPersonalInfo().getMobile(),
                employee.getPersonalInfo().getEmail(),
                employee.getExtensionNo(),
                employee.getProfileImageKey());
    }
}

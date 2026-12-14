package com.goodlifecoder.groupware.hr.employee.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.goodlifecoder.groupware.hr.employee.Employee;
import com.goodlifecoder.groupware.hr.employee.EmployeeAssignment;
import com.goodlifecoder.groupware.hr.employee.EmployeeStatus;
import com.goodlifecoder.groupware.hr.employee.OrganizationNames;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 급여·근태가 부르는 직원 조회 한 줄 (서버 요청 명세서 「급여·근태용 직원 조회」).
 * 인적사항(생년월일·주소·연락처 등)은 넣지 않는다. 보관 기간이 지난 퇴사자는 id·status 외 모두 null.
 */
public record EmployeeLookupResponse(
        Long id,
        UUID userId,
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
        String employmentTypeCode,
        /* 목록에 date 를 줬을 때만: 그날 휴직 중이었는지 */
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean onLeave
) {
    /** mainAssignment 는 퇴사자면 null */
    public static EmployeeLookupResponse of(Employee employee, EmployeeAssignment mainAssignment,
                                            OrganizationNames names, Boolean onLeave) {
        Long departmentId = mainAssignment == null ? null : mainAssignment.getDepartmentId();
        Long positionId = mainAssignment == null ? null : mainAssignment.getPositionId();
        return new EmployeeLookupResponse(
                employee.getId(),
                employee.getUserId(),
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
                employee.getEmploymentTypeCode(),
                onLeave);
    }
}

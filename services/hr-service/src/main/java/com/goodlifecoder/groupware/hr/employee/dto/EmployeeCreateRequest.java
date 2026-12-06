package com.goodlifecoder.groupware.hr.employee.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 직원 등록 값 (채용 발령 확정이 대상자 행으로 만든다 — API 요청 본문 아님). 등록과 동시에 주소속(MAIN) 1건과 입사(HIRE) 이력 1건이 만들어진다.
 * 인적사항(연락처·주소 등)은 등록 후 '인적사항 저장' 으로 입력한다.
 */
public record EmployeeCreateRequest(
        @NotBlank @Size(max = 30) String empNo,
        @NotBlank @Size(max = 50) String name,
        @NotNull LocalDate hireDate,
        @NotNull Long departmentId,
        Long positionId,
        Long gradeId,
        Long jobId,
        @Size(max = 30) String employmentTypeCode,
        @Size(max = 30) String jobFamilyCode,
        @Size(max = 30) String recruitTypeCode,
        @Size(max = 30) String workplaceCode
) {
}

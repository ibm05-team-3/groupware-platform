package com.goodlifecoder.groupware.hr.employee.dto;

/**
 * 직원용 직원 찾기(조직도·메신저 등): 업무 정보만.
 * 휴대폰·이메일·사진·입퇴사일·인적사항은 넣지 않는다 → 관리자용 목록(EmployeeSummaryResponse)과 따로 둔다.
 */
public record EmployeeDirectoryResponse(
        Long id,
        String empNo,
        String name,
        Long departmentId,
        String departmentName,
        String positionName,
        String extensionNo
) {
    public static EmployeeDirectoryResponse from(EmployeeSummaryResponse employee) {
        return new EmployeeDirectoryResponse(employee.id(), employee.empNo(), employee.name(),
                employee.departmentId(), employee.departmentName(), employee.positionName(), employee.extensionNo());
    }
}

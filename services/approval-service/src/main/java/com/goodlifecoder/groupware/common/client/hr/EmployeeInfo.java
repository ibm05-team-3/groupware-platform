package com.goodlifecoder.groupware.common.client.hr;

/**
 * hr-service로부터 조회한 직원 기본 정보.
 * 결재선 화면 표시와 결재 상신 시 기안자·결재자 스냅샷 저장에 사용한다.
 *
 * @param employeeId     hr-service employees.id
 * @param name           직원 성명
 * @param departmentName 소속 부서명 (없으면 null)
 * @param positionName   직위명 (예: 팀장, 부서장 — 없으면 null)
 */
public record EmployeeInfo(
        Long employeeId,
        String name,
        String departmentName,
        String positionName
) {
}
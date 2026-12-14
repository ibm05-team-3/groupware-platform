package com.goodlifecoder.groupware.hr.employee.dto;

import com.goodlifecoder.groupware.hr.employee.EmployeeStatus;

/**
 * 직원 목록·사번 팝업 조회 조건.
 *  status 없음        → 퇴사자를 뺀 전체 (재직 + 휴직). 사번 팝업 등 기본값
 *  status 없음 + includeResigned=true → 퇴사자까지 전체 (인사정보 재직상태 '전체'). status 가 있으면 includeResigned 는 무시
 *  employmentTypeCode → 근무형태 (임원·정규직 …)
 *  departmentId       → 그 부서에 현재 소속 (퇴사자는 소속이 모두 끝나 includeResigned 여도 나오지 않음)
 *  keyword            → 사번 또는 성명 포함
 */
public record EmployeeSearchCondition(
        EmployeeStatus status,
        boolean includeResigned,
        String employmentTypeCode,
        Long departmentId,
        String keyword
) {
}

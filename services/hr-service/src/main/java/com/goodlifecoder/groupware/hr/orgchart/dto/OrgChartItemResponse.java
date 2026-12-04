package com.goodlifecoder.groupware.hr.orgchart.dto;

/**
 * 조직도 세부 목록 한 줄. 트리 순서(부모 다음에 자식)로 정렬되어 있고 depth 로 들여쓰기한다.
 * 부서장 직위 = 부서장의 현재 주소속 직위.
 */
public record OrgChartItemResponse(
        Long departmentId,
        String departmentCode,
        String departmentName,
        Long parentDepartmentId,
        int sortOrder,
        int depth,
        Long headEmployeeId,
        String headEmpNo,
        String headName,
        String headPositionName,
        boolean useYn
) {
}

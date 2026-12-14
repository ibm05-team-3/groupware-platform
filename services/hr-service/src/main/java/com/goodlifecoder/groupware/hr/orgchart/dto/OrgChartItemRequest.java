package com.goodlifecoder.groupware.hr.orgchart.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** 조직도 세부 트리 한 칸. 저장은 트리 전체를 한 번에 보낸다 (드래그로 여러 칸이 함께 바뀌므로) */
public record OrgChartItemRequest(
        @NotNull Long departmentId,
        Long parentDepartmentId,
        @NotNull @PositiveOrZero Integer sortOrder,
        Long headEmployeeId
) {
}

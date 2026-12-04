package com.goodlifecoder.groupware.hr.orgchart.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** 조직도 목록 한 행. id 가 없으면 추가(현재 부서 구조로 시작), 있으면 수정. 미확정일 때만 */
public record OrgChartRequest(
        Long id,
        @NotNull LocalDate revisionDate,
        @NotBlank @Size(max = 100) String name
) {
}

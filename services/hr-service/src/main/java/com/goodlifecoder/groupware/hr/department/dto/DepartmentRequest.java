package com.goodlifecoder.groupware.hr.department.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 부서코드 그리드 한 행. id 가 없으면 추가, 있으면 수정.
 * parentDepartmentId 는 새 부서를 만들 때만 쓴다 (기존 부서의 위치 변경은 조직도 확정으로만).
 */
public record DepartmentRequest(
        Long id,
        Long parentDepartmentId,
        @NotBlank @Size(max = 30) String code,
        @NotBlank @Size(max = 100) String name,
        @Size(max = 100) String nameEn,
        @Size(max = 100) String abbrName,
        @Size(max = 30) String workLocationCode,
        @Size(max = 30) String researchAdminCode,
        Long delegatedDepartmentId,
        @Size(max = 500) String remark,
        @NotNull Boolean useYn
) {
}

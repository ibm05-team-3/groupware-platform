package com.goodlifecoder.groupware.hr.grade.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** 직급 그리드 한 행. id 가 없으면 추가, 있으면 수정. tenant_id 는 받지 않는다 */
public record GradeRequest(
        Long id,
        @NotBlank @Size(max = 30) String code,
        @NotBlank @Size(max = 50) String name,
        @Size(max = 100) String nameEn,
        Boolean promotionYn,
        @PositiveOrZero Integer sortOrder,
        @Size(max = 500) String remark,
        @NotNull Boolean useYn
) {
    public int sortOrderOrDefault() {
        return sortOrder == null ? 0 : sortOrder;
    }

    public boolean promotion() {
        return Boolean.TRUE.equals(promotionYn);
    }
}

package com.goodlifecoder.groupware.hr.commoncode.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** 공통코드 그리드 한 행. id 가 없으면 추가, 있으면 수정 (코드 값은 수정 불가) */
public record CommonCodeRequest(
        Long id,
        @NotBlank @Size(max = 30) String code,
        @NotBlank @Size(max = 100) String name,
        @Size(max = 100) String nameEn,
        @Size(max = 50) String abbrName,
        @Size(max = 50) String abbrNameEn,
        @PositiveOrZero Integer sortOrder,
        @Size(max = 100) String ref1,
        @Size(max = 100) String ref2,
        @Size(max = 500) String remark,
        @NotNull Boolean useYn
) {
    public int sortOrderOrDefault() {
        return sortOrder == null ? 0 : sortOrder;
    }
}

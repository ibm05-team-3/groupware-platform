package com.goodlifecoder.groupware.hr.commoncode.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** 공통코드 그룹 그리드 한 행. id 가 없으면 추가, 있으면 수정 */
public record CommonCodeGroupRequest(
        Long id,
        @NotBlank @Size(max = 50) @Pattern(regexp = "[A-Z0-9_]+", message = "그룹코드는 영문 대문자·숫자·_ 만 사용할 수 있습니다.")
        String groupCode,
        @NotBlank @Size(max = 100) String name,
        @PositiveOrZero Integer sortOrder,
        @Size(max = 500) String remark,
        @NotNull Boolean useYn
) {
    public int sortOrderOrDefault() {
        return sortOrder == null ? 0 : sortOrder;
    }
}

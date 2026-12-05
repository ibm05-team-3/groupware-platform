package com.goodlifecoder.groupware.hr.favorite.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 즐겨찾기에 넣을 화면 주소 하나. 메뉴 주소 모양만 (소문자, 끝 /·?쿼리·#·공백 불가 → 같은 화면이 다른 표기로 따로 저장되지 않게) */
public record FavoriteRequest(
        @NotNull(message = "path 는 필수입니다.")
        @Size(max = 200, message = "화면 주소는 200자까지입니다.")
        @Pattern(regexp = "(/[a-z0-9_-]+)+", message = "화면 주소 형식이 아닙니다. 예) /hr/jobs")
        String path
) {
}

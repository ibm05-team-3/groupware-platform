package com.goodlifecoder.groupware.approval.dto.form;

import com.goodlifecoder.groupware.approval.domain.enums.ApprovalFieldType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 결재 양식 생성·수정 시 개별 입력 필드를 전달받는 요청 DTO.
 *
 * @param fieldKey    문서 form_data JSON에서 사용할 영문 키 (예: leave_type, start_date)
 * @param fieldName   화면에 표시할 필드 라벨 (예: 휴가 유형, 시작일)
 * @param fieldType   입력 필드 유형 (TEXT, TEXTAREA, DATE, NUMBER, SELECT, ITEM_LIST)
 * @param optionsJson SELECT 선택지 배열 또는 ITEM_LIST 하위 컬럼 정의 JSON (해당 유형 외에는 null)
 * @param required    필수 입력 여부
 * @param sortOrder   화면 표시 순서 (null이면 요청 배열 순번으로 자동 부여)
 */
public record ApprovalFormFieldRequest(
        @NotBlank(message = "필드 키는 필수입니다.")
        @Pattern(
                regexp = "^[a-zA-Z][a-zA-Z0-9_]{0,49}$",
                message = "필드 키는 영문자로 시작하며 영문·숫자·밑줄(_)만 최대 50자까지 입력할 수 있습니다."
        )
        String fieldKey,

        @NotBlank(message = "필드명은 필수입니다.")
        @Size(max = 100, message = "필드명은 최대 100자까지 입력할 수 있습니다.")
        String fieldName,

        @NotNull(message = "필드 유형은 필수입니다.")
        ApprovalFieldType fieldType,

        Object optionsJson,

        boolean required,

        @Min(value = 0, message = "정렬 순서는 0 이상이어야 합니다.")
        Integer sortOrder
) {
}
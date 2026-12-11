package com.goodlifecoder.groupware.approval.dto.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * 기본 양식 불러오기 요청.
 *
 * @param codes 불러올 기본 양식 코드 (1개 이상. 고른 것만 만들어진다)
 */
public record ApprovalFormTemplateImportRequest(
        @NotEmpty(message = "불러올 기본 양식을 1개 이상 선택해 주세요.")
        List<@NotBlank(message = "양식 코드는 비워 둘 수 없습니다.") String> codes
) {
}

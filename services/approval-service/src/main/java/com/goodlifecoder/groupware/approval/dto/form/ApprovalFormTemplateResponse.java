package com.goodlifecoder.groupware.approval.dto.form;

import java.util.List;

/**
 * 기본 양식 목록 한 줄.
 *
 * @param code         양식 코드
 * @param name         양식 이름
 * @param fieldCount   입력 필드 개수
 * @param fieldNames   입력 필드 이름 (미리보기용)
 * @param alreadyAdded 이 테넌트에 같은 코드의 양식이 이미 있으면 true (다시 불러올 수 없다)
 */
public record ApprovalFormTemplateResponse(
        String code,
        String name,
        int fieldCount,
        List<String> fieldNames,
        boolean alreadyAdded
) {
    public static ApprovalFormTemplateResponse of(ApprovalFormTemplate template, boolean alreadyAdded) {
        List<String> names = template.fields().stream()
                .map(ApprovalFormFieldRequest::fieldName)
                .toList();
        return new ApprovalFormTemplateResponse(
                template.code(), template.name(), names.size(), names, alreadyAdded
        );
    }
}

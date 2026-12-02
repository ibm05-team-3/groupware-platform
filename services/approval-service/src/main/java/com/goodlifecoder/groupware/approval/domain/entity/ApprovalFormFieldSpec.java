package com.goodlifecoder.groupware.approval.domain.entity;

import com.goodlifecoder.groupware.approval.domain.enums.ApprovalFieldType;

/**
 * approval_forms.fields_json(JSONB) 배열 안에 저장되는 개별 입력 필드 정의 값 객체.
 */
public record ApprovalFormFieldSpec(
        String fieldKey,
        String fieldName,
        ApprovalFieldType fieldType,
        Object optionsJson,
        boolean required,
        int sortOrder
) {
}
package com.goodlifecoder.groupware.approval.dto.form;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalFormFieldSpec;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalFieldType;

/** 결재 양식 입력 필드 응답 DTO. */
public record ApprovalFormFieldResponse(
        String fieldKey,
        String fieldName,
        ApprovalFieldType fieldType,
        Object optionsJson,
        boolean required,
        int sortOrder
) {
    public static ApprovalFormFieldResponse from(ApprovalFormFieldSpec spec) {
        return new ApprovalFormFieldResponse(
                spec.fieldKey(),
                spec.fieldName(),
                spec.fieldType(),
                spec.optionsJson(),
                spec.required(),
                spec.sortOrder()
        );
    }
}
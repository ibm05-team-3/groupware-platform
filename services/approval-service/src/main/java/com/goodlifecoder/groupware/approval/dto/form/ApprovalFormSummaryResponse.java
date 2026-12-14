package com.goodlifecoder.groupware.approval.dto.form;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalForm;

import java.time.Instant;

/** 양식 목록 요약 응답 DTO. */
public record ApprovalFormSummaryResponse(
        Long id,
        String code,
        String name,
        Long defaultLineId,
        boolean active,
        int fieldCount,
        Integer version,
        Instant updatedAt
) {
    public static ApprovalFormSummaryResponse from(ApprovalForm form) {
        int count = form.getFields() == null ? 0 : form.getFields().size();
        return new ApprovalFormSummaryResponse(
                form.getId(),
                form.getCode(),
                form.getName(),
                form.getDefaultLineId(),
                form.isActive(),
                count,
                form.getVersion(),
                form.getUpdatedAt()
        );
    }
}
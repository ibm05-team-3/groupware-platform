package com.goodlifecoder.groupware.approval.dto.form;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalForm;

import java.time.Instant;
import java.util.List;

/** 양식 상세 응답 DTO (입력 필드 정의 전체 포함). */
public record ApprovalFormDetailResponse(
        Long id,
        String code,
        String name,
        Long defaultLineId,
        boolean active,
        Integer version,
        Instant createdAt,
        Instant updatedAt,
        List<ApprovalFormFieldResponse> fields
) {
    public static ApprovalFormDetailResponse from(ApprovalForm form) {
        List<ApprovalFormFieldResponse> fieldResponses = form.getFields() == null
                ? List.of()
                : form.getFields().stream().map(ApprovalFormFieldResponse::from).toList();
        return new ApprovalFormDetailResponse(
                form.getId(),
                form.getCode(),
                form.getName(),
                form.getDefaultLineId(),
                form.isActive(),
                form.getVersion(),
                form.getCreatedAt(),
                form.getUpdatedAt(),
                fieldResponses
        );
    }
}
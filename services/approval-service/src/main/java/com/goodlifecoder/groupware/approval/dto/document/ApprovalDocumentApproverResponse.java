package com.goodlifecoder.groupware.approval.dto.document;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocumentApprover;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalApproverStatus;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType;

import java.time.Instant;

/**
 * 결재 문서 상세 화면 우측 '결재선' 카드의 개별 단계 응답 DTO.
 * 상신 시점의 스냅샷(이름·부서·직위)과 처리 상태·의견·처리 시각을 반환한다.
 */
public record ApprovalDocumentApproverResponse(
        Long id,
        ApprovalStepType stepType,
        Integer stepOrder,
        Long employeeId,
        String name,
        String departmentName,
        String positionName,
        ApprovalApproverStatus status,
        String comment,
        Instant actedAt
) {
    /** 엔티티를 응답 DTO로 변환한다. */
    public static ApprovalDocumentApproverResponse from(ApprovalDocumentApprover entity) {
        return new ApprovalDocumentApproverResponse(
                entity.getId(),
                entity.getStepType(),
                entity.getStepOrder(),
                entity.getApproverEmployeeId(),
                entity.getApproverName(),
                entity.getApproverDepartmentName(),
                entity.getApproverPositionName(),
                entity.getStatus(),
                entity.getComment(),
                entity.getActedAt()
        );
    }
}
package com.goodlifecoder.groupware.approval.dto.document;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocument;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalApproverStatus;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalDocumentStatus;

import java.time.Instant;

/**
 * 결재함 목록 테이블의 한 행을 표현하는 응답 DTO.
 * 화면 컬럼: 문서번호 · 양식 · 제목 · 기안자 · 기안일 · 진행(currentStep / totalSteps) · 내 상태
 */
public record ApprovalDocumentSummaryResponse(
        Long id,
        String docNo,
        Long formId,
        String formCode,
        String formName,
        String title,
        Long drafterEmployeeId,
        String drafterName,
        String drafterDepartmentName,
        ApprovalDocumentStatus status,
        Integer currentStep,
        Integer totalSteps,
        ApprovalApproverStatus myApproverStatus,
        Instant submittedAt,
        Instant completedAt,
        Instant createdAt
) {
    /** 문서 엔티티와 현재 로그인 직원의 결재 상태(해당 없으면 null)로 목록 행 DTO를 생성한다. */
    public static ApprovalDocumentSummaryResponse of(
            ApprovalDocument doc,
            ApprovalApproverStatus myApproverStatus
    ) {
        return new ApprovalDocumentSummaryResponse(
                doc.getId(),
                doc.getDocNo(),
                doc.getFormId(),
                doc.getFormCode(),
                doc.getFormName(),
                doc.getTitle(),
                doc.getDrafterEmployeeId(),
                doc.getDrafterName(),
                doc.getDrafterDepartmentName(),
                doc.getStatus(),
                doc.getCurrentStep(),
                doc.getTotalSteps(),
                myApproverStatus,
                doc.getSubmittedAt(),
                doc.getCompletedAt(),
                doc.getCreatedAt()
        );
    }
}
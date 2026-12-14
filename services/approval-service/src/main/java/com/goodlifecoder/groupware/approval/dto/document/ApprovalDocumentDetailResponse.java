package com.goodlifecoder.groupware.approval.dto.document;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalAttachment;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocument;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocumentApprover;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalDocumentStatus;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 결재 문서 상세 응답 DTO (화면 버튼 노출 플래그 포함). */
public record ApprovalDocumentDetailResponse(
        Long id,
        String docNo,
        Long formId,
        String formCode,
        String formName,
        Long drafterEmployeeId,
        String drafterName,
        String drafterDepartmentName,
        String drafterPositionName,
        String title,
        Map<String, Object> formData,
        ApprovalDocumentStatus status,
        Integer currentStep,
        Integer totalSteps,
        Long redraftOfId,
        Integer version,
        Instant submittedAt,
        Instant completedAt,
        Instant createdAt,
        Instant updatedAt,
        List<ApprovalDocumentApproverResponse> approvers,
        List<ApprovalDocumentApproverResponse> references,
        List<ApprovalAttachmentResponse> attachments,
        boolean canEdit,
        boolean canDelete,
        boolean canApprove,
        boolean canReject,
        boolean canWithdraw,
        boolean canRedraft
) {
    public static ApprovalDocumentDetailResponse of(
            ApprovalDocument doc,
            List<ApprovalDocumentApprover> allApprovers,
            List<ApprovalAttachment> attachments,
            boolean canEdit,
            boolean canDelete,
            boolean canApprove,
            boolean canReject,
            boolean canWithdraw,
            boolean canRedraft
    ) {
        List<ApprovalDocumentApproverResponse> approverList = new ArrayList<>();
        List<ApprovalDocumentApproverResponse> referenceList = new ArrayList<>();
        for (ApprovalDocumentApprover approver : allApprovers) {
            ApprovalDocumentApproverResponse dto = ApprovalDocumentApproverResponse.from(approver);
            if (approver.getStepType() == ApprovalStepType.APPROVAL) {
                approverList.add(dto);
            } else {
                referenceList.add(dto);
            }
        }

        return new ApprovalDocumentDetailResponse(
                doc.getId(),
                doc.getDocNo(),
                doc.getFormId(),
                doc.getFormCode(),
                doc.getFormName(),
                doc.getDrafterEmployeeId(),
                doc.getDrafterName(),
                doc.getDrafterDepartmentName(),
                doc.getDrafterPositionName(),
                doc.getTitle(),
                doc.getFormData(),
                doc.getStatus(),
                doc.getCurrentStep(),
                doc.getTotalSteps(),
                doc.getRedraftOfId(),
                doc.getVersion(),
                doc.getSubmittedAt(),
                doc.getCompletedAt(),
                doc.getCreatedAt(),
                doc.getUpdatedAt(),
                approverList,
                referenceList,
                attachments.stream().map(ApprovalAttachmentResponse::from).toList(),
                canEdit,
                canDelete,
                canApprove,
                canReject,
                canWithdraw,
                canRedraft
        );
    }
}
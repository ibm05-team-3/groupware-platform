package com.goodlifecoder.groupware.approval.dto.document;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalAttachment;

import java.time.Instant;

/**
 * 결재 문서 상세 화면의 첨부파일 목록 항목 응답 DTO.
 * 내부 스토리지 경로(fileKey)는 보안상 노출하지 않고 다운로드 API 식별자(id)만 반환한다.
 */
public record ApprovalAttachmentResponse(
        Long id,
        String fileName,
        Long fileSize,
        String contentType,
        Instant createdAt
) {
    /** 엔티티를 응답 DTO로 변환한다. */
    public static ApprovalAttachmentResponse from(ApprovalAttachment entity) {
        return new ApprovalAttachmentResponse(
                entity.getId(),
                entity.getFileName(),
                entity.getFileSize(),
                entity.getContentType(),
                entity.getCreatedAt()
        );
    }
}
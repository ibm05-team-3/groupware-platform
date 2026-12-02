package com.goodlifecoder.groupware.approval.dto.document;

import jakarta.validation.constraints.Size;

/**
 * 결재 승인·반려 시 의견을 전달하는 요청 DTO.
 * - 승인(POST /approve): comment 선택 입력
 * - 반려(POST /reject): comment 필수 입력 (ApprovalDocumentService에서 공백 검증)
 */
public record ApprovalActionRequest(
        @Size(max = 1000, message = "결재 의견은 최대 1000자까지 입력할 수 있습니다.")
        String comment
) {
}
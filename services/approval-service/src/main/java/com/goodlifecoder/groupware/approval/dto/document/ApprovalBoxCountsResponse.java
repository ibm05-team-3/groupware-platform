package com.goodlifecoder.groupware.approval.dto.document;

/**
 * 결재함 상단 탭별 건수 응답 DTO (예: "결재 대기함 3" 배지 표시).
 *
 * @param draft     기안함 건수 (내가 기안한 전체 문서)
 * @param pending   결재 대기함 건수 (현재 내가 결재할 차례인 문서)
 * @param completed 완료함 건수 (내가 승인 또는 반려 처리한 문서)
 * @param reference 참조함 건수 (내가 참조자로 지정된 상신 문서)
 */
public record ApprovalBoxCountsResponse(
        long draft,
        long pending,
        long completed,
        long reference
) {
}
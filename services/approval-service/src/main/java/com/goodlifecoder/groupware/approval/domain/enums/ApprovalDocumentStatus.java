package com.goodlifecoder.groupware.approval.domain.enums;

/**
 * 결재 문서 전체 상태.
 * DB CHECK 제약(approval_documents.status)과 1:1 매핑된다.
 */
public enum ApprovalDocumentStatus {
    /** 임시저장: 기안자만 조회·수정·삭제 가능, 문서번호 미발급 */
    DRAFT,
    /** 진행중: 상신 완료되어 결재선 순차 진행 중, 수정 불가 */
    IN_PROGRESS,
    /** 최종 승인 완료: 수정 불가 */
    APPROVED,
    /** 반려 완료: 수정 불가 (복사해서 다시 기안 가능) */
    REJECTED,
    /** 기안 회수: 1단계 결재 전 기안자가 회수한 상태, 임시저장처럼 수정 후 재상신 가능 */
    WITHDRAWN
}
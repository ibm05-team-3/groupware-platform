package com.goodlifecoder.groupware.approval.domain.enums;

/**
 * 문서별 개별 결재자/참조자의 처리 상태.
 * DB CHECK 제약(approval_document_approvers.status)과 1:1 매핑된다.
 */
public enum ApprovalApproverStatus {
    /** 앞 단계 결재를 기다리는 대기 상태 (참조자는 항상 PENDING 유지) */
    PENDING,
    /** 현재 결재할 차례 (결재 대기함에 노출되는 유일한 상태) */
    CURRENT,
    /** 해당 결재자가 승인 완료 */
    APPROVED,
    /** 해당 결재자가 반려 처리 */
    REJECTED,
    /** 앞 단계 반려 또는 기안 회수로 인해 결재 차례가 오지 않고 생략됨 */
    SKIPPED
}
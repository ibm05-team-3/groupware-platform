package com.goodlifecoder.groupware.approval.domain.enums;

/**
 * 결재선 단계 구분.
 * DB CHECK 제약(approval_line_steps.step_type, approval_document_approvers.step_type)과 1:1 매핑된다.
 */
public enum ApprovalStepType {
    /** 순차적으로 승인/반려를 수행하는 결재자 */
    APPROVAL,
    /** 결재 권한은 없으나 문서를 열람하는 참조자 */
    REFERENCE
}
package com.goodlifecoder.groupware.approval.domain.entity;

import com.goodlifecoder.groupware.approval.domain.enums.ApprovalApproverStatus;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType;
import com.goodlifecoder.groupware.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * 문서별 결재자 · 참조자 엔티티 (테이블: approval_document_approvers).
 * 상신 시 결재선 정보를 문서에 복사(스냅샷)해 저장하므로,
 * 이후 결재선 템플릿이나 직원의 부서/직위가 변경되어도 영향받지 않는다.
 */
@Getter
@Entity
@Table(name = "approval_document_approvers")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApprovalDocumentApprover extends BaseTimeEntity {

    /** 식별자 */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 회사(테넌트) 식별자 */
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** 소속 결재 문서 ID (복합 FK: tenant_id, document_id) */
    @Column(name = "document_id", nullable = false, updatable = false)
    private Long documentId;

    /** 단계 구분 (APPROVAL: 결재자, REFERENCE: 참조자) */
    @Enumerated(EnumType.STRING)
    @Column(name = "step_type", nullable = false, length = 20)
    private ApprovalStepType stepType;

    /** 결재 순번 (1부터 순차 진행) */
    @Column(name = "step_order", nullable = false)
    private Integer stepOrder;

    /** 결재자/참조자 직원 ID (hr-service employees.id) */
    @Column(name = "approver_employee_id", nullable = false)
    private Long approverEmployeeId;

    /** [스냅샷] 결재자/참조자 성명 */
    @Column(name = "approver_name", nullable = false, length = 50)
    private String approverName;

    /** [스냅샷] 결재자/참조자 부서명 */
    @Column(name = "approver_department_name", length = 100)
    private String approverDepartmentName;

    /** [스냅샷] 결재자/참조자 직위명 */
    @Column(name = "approver_position_name", length = 50)
    private String approverPositionName;

    /** 결재 처리 상태 (PENDING, CURRENT, APPROVED, REJECTED, SKIPPED) */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ApprovalApproverStatus status;

    /** 승인 의견 또는 반려 사유 (반려 시 필수) */
    @Column(name = "comment", length = 1000)
    private String comment;

    /** 승인 또는 반려 처리 일시 */
    @Column(name = "acted_at")
    private Instant actedAt;

    private ApprovalDocumentApprover(
            UUID tenantId,
            Long documentId,
            ApprovalStepType stepType,
            Integer stepOrder,
            Long approverEmployeeId,
            String approverName,
            String approverDepartmentName,
            String approverPositionName,
            ApprovalApproverStatus initialStatus
    ) {
        this.tenantId = tenantId;
        this.documentId = documentId;
        this.stepType = stepType;
        this.stepOrder = stepOrder;
        this.approverEmployeeId = approverEmployeeId;
        this.approverName = approverName;
        this.approverDepartmentName = approverDepartmentName;
        this.approverPositionName = approverPositionName;
        this.status = initialStatus;
    }

    /** 문서 결재자/참조자 행을 생성한다. */
    public static ApprovalDocumentApprover create(
            UUID tenantId,
            Long documentId,
            ApprovalStepType stepType,
            Integer stepOrder,
            Long approverEmployeeId,
            String approverName,
            String approverDepartmentName,
            String approverPositionName,
            ApprovalApproverStatus initialStatus
    ) {
        return new ApprovalDocumentApprover(
                tenantId, documentId, stepType, stepOrder,
                approverEmployeeId, approverName, approverDepartmentName, approverPositionName,
                initialStatus
        );
    }

    /** 이 결재자의 상태를 '내 차례(CURRENT)'로 전환한다. */
    public void markCurrent() {
        this.status = ApprovalApproverStatus.CURRENT;
    }

    /** 현재 차례인 결재자가 승인 처리한다. */
    public void approve(String comment, Instant actedAt) {
        if (this.status != ApprovalApproverStatus.CURRENT) {
            throw new IllegalStateException("현재 결재 차례인 결재자만 승인할 수 있습니다.");
        }
        this.status = ApprovalApproverStatus.APPROVED;
        this.comment = comment;
        this.actedAt = actedAt;
    }

    /**
     * 현재 차례인 결재자가 반려 처리한다.
     * DB CHECK 제약(chk_approval_doc_approvers_reject)에 따라 반려 사유는 공백 불가.
     */
    public void reject(String comment, Instant actedAt) {
        if (this.status != ApprovalApproverStatus.CURRENT) {
            throw new IllegalStateException("현재 결재 차례인 결재자만 반려할 수 있습니다.");
        }
        if (comment == null || comment.isBlank()) {
            throw new IllegalArgumentException("반려 시 사유를 반드시 입력해야 합니다.");
        }
        this.status = ApprovalApproverStatus.REJECTED;
        this.comment = comment.trim();
        this.actedAt = actedAt;
    }

    /** 앞 단계 반려 또는 기안 회수로 인해 남은 결재자를 생략(SKIPPED) 처리한다. */
    public void skip() {
        this.status = ApprovalApproverStatus.SKIPPED;
    }
}
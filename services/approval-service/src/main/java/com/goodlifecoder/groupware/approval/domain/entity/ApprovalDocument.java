package com.goodlifecoder.groupware.approval.domain.entity;

import com.goodlifecoder.groupware.approval.domain.enums.ApprovalDocumentStatus;
import com.goodlifecoder.groupware.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 결재 문서 엔티티 (테이블: approval_documents).
 * 상태 흐름: DRAFT(임시저장) → IN_PROGRESS(진행중) → APPROVED(승인) / REJECTED(반려) / WITHDRAWN(회수 종결)
 *
 * 한 번 상신된 문서는 회수·반려·승인 여부와 관계없이 원문을 수정하지 않고 불변으로 보관한다.
 * 회수 또는 반려된 문서를 다시 올릴 때는 redraft_of_id로 원본을 참조하는 새 문서를 생성한다.
 */
@Getter
@Entity
@Table(name = "approval_documents")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApprovalDocument extends BaseTimeEntity {

    /** 문서 식별자 */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 회사(테넌트) 식별자 */
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** 문서번호 (임시저장 시 null, 상신 시 채번. 예: VAC-202612-0001) */
    @Column(name = "doc_no", length = 40)
    private String docNo;

    /** 사용한 양식 ID (복합 FK: tenant_id, form_id) */
    @Column(name = "form_id", nullable = false, updatable = false)
    private Long formId;

    /** [스냅샷] 양식 코드 (Kafka 연동 시 양식 판별 기준) */
    @Column(name = "form_code", nullable = false, updatable = false, length = 20)
    private String formCode;

    /** [스냅샷] 양식 이름 */
    @Column(name = "form_name", nullable = false, updatable = false, length = 100)
    private String formName;

    /** 기안자 직원 ID (hr-service employees.id) */
    @Column(name = "drafter_employee_id", nullable = false, updatable = false)
    private Long drafterEmployeeId;

    /** 기안자 계정 ID (user-service users.id, JWT sub) */
    @Column(name = "drafter_user_id", nullable = false, updatable = false)
    private UUID drafterUserId;

    /** [스냅샷] 기안자 성명 */
    @Column(name = "drafter_name", nullable = false, updatable = false, length = 50)
    private String drafterName;

    /** [스냅샷] 기안자 부서명 */
    @Column(name = "drafter_department_name", updatable = false, length = 100)
    private String drafterDepartmentName;

    /** [스냅샷] 기안자 직위명 */
    @Column(name = "drafter_position_name", updatable = false, length = 50)
    private String drafterPositionName;

    /** 문서 제목 */
    @Column(name = "title", nullable = false, length = 200)
    private String title;

    /** 양식 입력 필드에 작성한 값 (PostgreSQL JSONB 객체) */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "form_data", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> formData = new HashMap<>();

    /** 문서 진행 상태 */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ApprovalDocumentStatus status;

    /** 현재 결재 차례 단계 번호 (임시저장/회수=0, 진행중=1..totalSteps) */
    @Column(name = "current_step", nullable = false)
    private Integer currentStep;

    /** 전체 결재 단계 수 (참조자 제외) */
    @Column(name = "total_steps", nullable = false)
    private Integer totalSteps;

    /** 반려·회수 문서 '복사해서 다시 기안'으로 생성된 경우 원본 문서 ID */
    @Column(name = "redraft_of_id", updatable = false)
    private Long redraftOfId;

    /** 결재 상신 일시 */
    @Column(name = "submitted_at")
    private Instant submittedAt;

    /** 최종 승인·반려·회수 종결 일시 */
    @Column(name = "completed_at")
    private Instant completedAt;

    /** 낙관적 락 버전 — 결재자 승인/반려와 기안자 회수가 동시에 충돌하는 것을 방지 */
    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    private ApprovalDocument(
            UUID tenantId,
            Long formId,
            String formCode,
            String formName,
            Long drafterEmployeeId,
            UUID drafterUserId,
            String drafterName,
            String drafterDepartmentName,
            String drafterPositionName,
            String title,
            Map<String, Object> formData,
            Integer totalSteps,
            Long redraftOfId
    ) {
        this.tenantId = tenantId;
        this.formId = formId;
        this.formCode = formCode;
        this.formName = formName;
        this.drafterEmployeeId = drafterEmployeeId;
        this.drafterUserId = drafterUserId;
        this.drafterName = drafterName;
        this.drafterDepartmentName = drafterDepartmentName;
        this.drafterPositionName = drafterPositionName;
        this.title = title;
        this.formData = formData != null ? new HashMap<>(formData) : new HashMap<>();
        this.status = ApprovalDocumentStatus.DRAFT;
        this.currentStep = 0;
        this.totalSteps = totalSteps;
        this.redraftOfId = redraftOfId;
    }

    /** 새 결재 문서를 임시저장(DRAFT) 상태로 생성한다. */
    public static ApprovalDocument createDraft(
            UUID tenantId,
            Long formId,
            String formCode,
            String formName,
            Long drafterEmployeeId,
            UUID drafterUserId,
            String drafterName,
            String drafterDepartmentName,
            String drafterPositionName,
            String title,
            Map<String, Object> formData,
            int totalSteps,
            Long redraftOfId
    ) {
        return new ApprovalDocument(
                tenantId, formId, formCode, formName,
                drafterEmployeeId, drafterUserId, drafterName, drafterDepartmentName, drafterPositionName,
                title, formData, totalSteps, redraftOfId
        );
    }

    /** 수정 가능한 상태인지 확인한다. (임시저장 DRAFT만 수정 허용, 상신 이후 모든 상태는 불변) */
    public boolean isEditable() {
        return this.status == ApprovalDocumentStatus.DRAFT;
    }

    /** 임시저장 상태인 문서의 제목·입력값·결재 단계 수를 수정한다. */
    public void updateDraft(String title, Map<String, Object> formData, int totalSteps) {
        if (!isEditable()) {
            throw new IllegalStateException("임시저장 상태의 문서만 수정할 수 있습니다.");
        }
        this.title = title;
        this.formData = formData != null ? new HashMap<>(formData) : new HashMap<>();
        this.totalSteps = totalSteps;
    }

    /** 임시저장 문서를 상신(IN_PROGRESS) 처리하고 문서번호를 부여한다. */
    public void submit(String issuedDocNo, int totalSteps, Instant submittedAt) {
        if (!isEditable()) {
            throw new IllegalStateException("임시저장 상태의 문서만 상신할 수 있습니다.");
        }
        if (totalSteps < 1) {
            throw new IllegalArgumentException("결재자는 최소 1명 이상 지정해야 합니다.");
        }
        this.docNo = issuedDocNo;
        this.totalSteps = totalSteps;
        this.currentStep = 1;
        this.status = ApprovalDocumentStatus.IN_PROGRESS;
        this.submittedAt = submittedAt;
        this.completedAt = null;
    }

    /** 중간 결재자가 승인했을 때 다음 결재 단계로 이동한다. */
    public void advanceToNextStep() {
        if (this.status != ApprovalDocumentStatus.IN_PROGRESS || this.currentStep >= this.totalSteps) {
            throw new IllegalStateException("다음 결재 단계로 이동할 수 없는 상태입니다.");
        }
        this.currentStep += 1;
    }

    /** 마지막 결재자 승인 시 문서를 최종 승인(APPROVED) 상태로 종결한다. */
    public void markApproved(Instant completedAt) {
        if (this.status != ApprovalDocumentStatus.IN_PROGRESS) {
            throw new IllegalStateException("진행 중인 문서만 승인 완료할 수 있습니다.");
        }
        this.status = ApprovalDocumentStatus.APPROVED;
        this.completedAt = completedAt;
    }

    /** 결재자 반려 시 문서를 반려(REJECTED) 상태로 종결한다. */
    public void markRejected(Instant completedAt) {
        if (this.status != ApprovalDocumentStatus.IN_PROGRESS) {
            throw new IllegalStateException("진행 중인 문서만 반려할 수 있습니다.");
        }
        this.status = ApprovalDocumentStatus.REJECTED;
        this.completedAt = completedAt;
    }

    /**
     * 기안자가 상신한 문서를 회수(WITHDRAWN)하여 즉시 종결한다.
     * 1단계 결재자가 아직 처리하지 않은 상태(currentStep == 1)에서만 회수할 수 있다.
     */
    public void withdraw(Instant withdrawnAt) {
        if (this.status != ApprovalDocumentStatus.IN_PROGRESS || this.currentStep != 1) {
            throw new IllegalStateException("결재가 시작되기 전(1단계 대기) 상태에서만 회수할 수 있습니다.");
        }
        this.status = ApprovalDocumentStatus.WITHDRAWN;
        this.currentStep = 0;
        this.completedAt = withdrawnAt;
    }
}
package com.goodlifecoder.groupware.approval.domain.entity;

import com.goodlifecoder.groupware.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 결재선 템플릿 엔티티 (테이블: approval_lines).
 * 순차 결재자와 참조자의 직원 ID 목록을 JSONB 배열로 보관한다.
 */
@Getter
@Entity
@Table(name = "approval_lines")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApprovalLine extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    /** 소유 직원 ID (NULL이면 회사 공용 결재선) */
    @Column(name = "owner_employee_id")
    private Long ownerEmployeeId;

    /** 순차 결재자 직원 ID 목록 (인덱스 순서가 결재 순번) */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "approver_employee_ids", nullable = false, columnDefinition = "jsonb")
    private List<Long> approverEmployeeIds = new ArrayList<>();

    /** 참조자 직원 ID 목록 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "reference_employee_ids", nullable = false, columnDefinition = "jsonb")
    private List<Long> referenceEmployeeIds = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "use_yn", nullable = false, length = 1, columnDefinition = "CHAR(1)")
    private String useYn;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    private ApprovalLine(
            UUID tenantId,
            String name,
            Long ownerEmployeeId,
            List<Long> approverEmployeeIds,
            List<Long> referenceEmployeeIds,
            UUID createdBy
    ) {
        this.tenantId = tenantId;
        this.name = name;
        this.ownerEmployeeId = ownerEmployeeId;
        this.approverEmployeeIds = new ArrayList<>(approverEmployeeIds);
        this.referenceEmployeeIds = new ArrayList<>(referenceEmployeeIds);
        this.useYn = "Y";
        this.createdBy = createdBy;
    }

    /** 새 결재선 템플릿을 생성한다. */
    public static ApprovalLine create(
            UUID tenantId,
            String name,
            Long ownerEmployeeId,
            List<Long> approverEmployeeIds,
            List<Long> referenceEmployeeIds,
            UUID createdBy
    ) {
        return new ApprovalLine(tenantId, name, ownerEmployeeId, approverEmployeeIds, referenceEmployeeIds, createdBy);
    }

    /** 결재선 이름과 결재자·참조자 목록을 수정한다. */
    public void update(String name, List<Long> approverEmployeeIds, List<Long> referenceEmployeeIds) {
        this.name = name;
        this.approverEmployeeIds = new ArrayList<>(approverEmployeeIds);
        this.referenceEmployeeIds = new ArrayList<>(referenceEmployeeIds);
    }

    /** 결재선을 논리 삭제한다. */
    public void deactivate() {
        this.useYn = "N";
    }

    /** 회사 공용 결재선인지 여부를 반환한다. */
    public boolean isCommon() {
        return this.ownerEmployeeId == null;
    }
}
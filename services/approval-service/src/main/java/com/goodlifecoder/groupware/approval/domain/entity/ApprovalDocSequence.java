package com.goodlifecoder.groupware.approval.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * 문서번호 채번 카운터 엔티티 (테이블: approval_doc_sequences).
 * (tenant_id, form_code, year_month) 단위로 마지막 발급 순번을 관리한다.
 */
@Getter
@Entity
@Table(name = "approval_doc_sequences")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApprovalDocSequence {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "form_code", nullable = false, updatable = false, length = 20)
    private String formCode;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "year_month", nullable = false, updatable = false, length = 6, columnDefinition = "CHAR(6)")
    private String yearMonth;

    @Column(name = "last_seq", nullable = false)
    private Integer lastSeq;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** 순번을 1 증가시키고 완성된 문서번호("{formCode}-{yearMonth}-{4자리 순번}")를 반환한다. */
    public String issueNextDocNo() {
        this.lastSeq += 1;
        return String.format("%s-%s-%04d", this.formCode, this.yearMonth, this.lastSeq);
    }

    @PreUpdate
    protected void touchUpdatedAt() {
        this.updatedAt = Instant.now();
    }
}
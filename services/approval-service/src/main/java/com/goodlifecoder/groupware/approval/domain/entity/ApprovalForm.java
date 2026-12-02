package com.goodlifecoder.groupware.approval.domain.entity;

import com.goodlifecoder.groupware.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 결재 양식 엔티티 (테이블: approval_forms).
 * 동적 입력 필드 정의 목록을 fields_json(JSONB) 컬럼에 함께 저장한다.
 */
@Getter
@Entity
@Table(name = "approval_forms")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApprovalForm extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "code", nullable = false, length = 20)
    private String code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "default_line_id")
    private Long defaultLineId;

    /** 양식 입력 필드 정의 배열 (JSONB) */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "fields_json", nullable = false, columnDefinition = "jsonb")
    private List<ApprovalFormFieldSpec> fields = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "use_yn", nullable = false, length = 1, columnDefinition = "CHAR(1)")
    private String useYn;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    private ApprovalForm(
            UUID tenantId,
            String code,
            String name,
            Long defaultLineId,
            List<ApprovalFormFieldSpec> fields,
            UUID createdBy
    ) {
        this.tenantId = tenantId;
        this.code = code;
        this.name = name;
        this.defaultLineId = defaultLineId;
        this.fields = new ArrayList<>(fields);
        this.useYn = "Y";
        this.createdBy = createdBy;
    }

    /** 새 결재 양식을 생성한다. */
    public static ApprovalForm create(
            UUID tenantId,
            String code,
            String name,
            Long defaultLineId,
            List<ApprovalFormFieldSpec> fields,
            UUID createdBy
    ) {
        return new ApprovalForm(tenantId, code, name, defaultLineId, fields, createdBy);
    }

    /** 양식 코드, 이름, 기본 결재선, 입력 필드 목록을 수정한다. */
    public void update(String code, String name, Long defaultLineId, List<ApprovalFormFieldSpec> fields) {
        this.code = code;
        this.name = name;
        this.defaultLineId = defaultLineId;
        this.fields = new ArrayList<>(fields);
    }

    /** 양식의 사용/미사용 상태를 전환한다. */
    public void changeUseYn(boolean active) {
        this.useYn = active ? "Y" : "N";
    }

    /** 현재 사용 중인 양식인지 여부를 반환한다. */
    public boolean isActive() {
        return "Y".equals(this.useYn);
    }
}
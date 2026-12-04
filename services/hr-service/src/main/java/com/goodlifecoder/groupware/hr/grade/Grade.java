package com.goodlifecoder.groupware.hr.grade;

import com.goodlifecoder.groupware.hr.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.type.YesNoConverter;

import java.util.UUID;

/**
 * 직급 = 사원·대리·과장 등. 화면 순서는 sort_order(정렬순번).
 */
@Getter
@Entity
@Table(name = "grades",
        uniqueConstraints = @UniqueConstraint(name = "uq_grades_tenant_code", columnNames = {"tenant_id", "code"}),
        indexes = @Index(name = "idx_grades_tenant_use_yn", columnList = "tenant_id, use_yn"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Grade extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "code", nullable = false, length = 30)
    private String code;

    @Column(name = "name", nullable = false, length = 50)
    private String name;

    @Column(name = "name_en", length = 100)
    private String nameEn;

    /** 승진대상 직급 여부 (승진 심사 대상자 추출용) */
    @Convert(converter = YesNoConverter.class)
    @Column(name = "promotion_yn", nullable = false, length = 1)
    private boolean promotionYn;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "remark", length = 500)
    private String remark;

    @Convert(converter = YesNoConverter.class)
    @Column(name = "use_yn", nullable = false, length = 1)
    private boolean useYn;

    public static Grade create(UUID tenantId, String code, String name, String nameEn,
                               boolean promotionYn, int sortOrder, String remark, boolean useYn) {
        Grade grade = new Grade();
        grade.tenantId = tenantId;
        grade.update(code, name, nameEn, promotionYn, sortOrder, remark, useYn);
        return grade;
    }

    public void update(String code, String name, String nameEn, boolean promotionYn,
                       int sortOrder, String remark, boolean useYn) {
        this.code = code;
        this.name = name;
        this.nameEn = nameEn;
        this.promotionYn = promotionYn;
        this.sortOrder = sortOrder;
        this.remark = remark;
        this.useYn = useYn;
    }
}

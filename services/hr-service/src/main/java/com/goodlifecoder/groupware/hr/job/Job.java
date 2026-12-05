package com.goodlifecoder.groupware.hr.job;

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

/** 직무 = 개발·영업 등 업무 종류. 단순 기준정보 */
@Getter
@Entity
@Table(name = "jobs",
        uniqueConstraints = @UniqueConstraint(name = "uq_jobs_tenant_code", columnNames = {"tenant_id", "code"}),
        indexes = @Index(name = "idx_jobs_tenant_use_yn", columnList = "tenant_id, use_yn"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Job extends BaseTimeEntity {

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

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "remark", length = 500)
    private String remark;

    @Convert(converter = YesNoConverter.class)
    @Column(name = "use_yn", nullable = false, length = 1)
    private boolean useYn;

    public static Job create(UUID tenantId, String code, String name, String nameEn, int sortOrder,
                             String remark, boolean useYn) {
        Job job = new Job();
        job.tenantId = tenantId;
        job.update(code, name, nameEn, sortOrder, remark, useYn);
        return job;
    }

    public void update(String code, String name, String nameEn, int sortOrder, String remark, boolean useYn) {
        this.code = code;
        this.name = name;
        this.nameEn = nameEn;
        this.sortOrder = sortOrder;
        this.remark = remark;
        this.useYn = useYn;
    }

}

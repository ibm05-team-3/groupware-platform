package com.goodlifecoder.groupware.hr.commoncode;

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

/** 공통코드 그룹 (예: APPOINTMENT_TYPE = 발령구분) */
@Getter
@Entity
@Table(name = "common_code_groups",
        uniqueConstraints = @UniqueConstraint(name = "uq_common_code_groups_tenant_group",
                columnNames = {"tenant_id", "group_code"}),
        indexes = @Index(name = "idx_common_code_groups_tenant_use_yn", columnList = "tenant_id, use_yn"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CommonCodeGroup extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** 코드 값이 이 그룹명을 참조하므로 만든 뒤에는 바꾸지 않는다 */
    @Column(name = "group_code", nullable = false, length = 50, updatable = false)
    private String groupCode;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "remark", length = 500)
    private String remark;

    @Convert(converter = YesNoConverter.class)
    @Column(name = "use_yn", nullable = false, length = 1)
    private boolean useYn;

    public static CommonCodeGroup create(UUID tenantId, String groupCode, String name, int sortOrder, String remark) {
        CommonCodeGroup group = new CommonCodeGroup();
        group.tenantId = tenantId;
        group.groupCode = groupCode;
        group.name = name;
        group.sortOrder = sortOrder;
        group.remark = remark;
        group.useYn = true;
        return group;
    }

    public void update(String name, int sortOrder, String remark, boolean useYn) {
        this.name = name;
        this.sortOrder = sortOrder;
        this.remark = remark;
        this.useYn = useYn;
    }

}

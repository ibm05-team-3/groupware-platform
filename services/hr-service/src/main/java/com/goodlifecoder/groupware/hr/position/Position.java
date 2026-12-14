package com.goodlifecoder.groupware.hr.position;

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
 * 직위 = 팀장·본부장 같은 "자리" (현업 용어로 구 '직책'). 단순 기준정보.
 * 직원에게 직접 붙지 않고 소속(employee_assignments)에 붙는다 → 부서를 옮길 때 직위도 함께 바뀌므로 소속 기간별로 남긴다.
 */
@Getter
@Entity
@Table(name = "positions",
        uniqueConstraints = @UniqueConstraint(name = "uq_positions_tenant_code", columnNames = {"tenant_id", "code"}),
        indexes = @Index(name = "idx_positions_tenant_use_yn", columnList = "tenant_id, use_yn"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Position extends BaseTimeEntity {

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

    /** 사용여부 (사용 체크로 사용 중지. 행삭제는 물리삭제) */
    @Convert(converter = YesNoConverter.class)
    @Column(name = "use_yn", nullable = false, length = 1)
    private boolean useYn;

    public static Position create(UUID tenantId, String code, String name, String nameEn, int sortOrder,
                                  String remark, boolean useYn) {
        Position position = new Position();
        position.tenantId = tenantId;
        position.update(code, name, nameEn, sortOrder, remark, useYn);
        return position;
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

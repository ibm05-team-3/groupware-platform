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

/**
 * 공통코드 상세 (예: 발령구분 그룹의 10=승진, 80=퇴직).
 *
 * 직원·부서·발령은 코드 "값"(문자열)을 저장한다. 그래서 코드 값은 한 번 만들면 바꾸지 않고,
 * 안 쓰게 되면 사용여부만 'N' 으로 바꾼다 (과거 데이터의 코드가 뜻을 잃지 않도록).
 */
@Getter
@Entity
@Table(name = "common_codes",
        uniqueConstraints = @UniqueConstraint(name = "uq_common_codes_tenant_group_code",
                columnNames = {"tenant_id", "group_code", "code"}),
        indexes = @Index(name = "idx_common_codes_tenant_group_use_yn", columnList = "tenant_id, group_code, use_yn"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CommonCode extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "group_code", nullable = false, length = 50, updatable = false)
    private String groupCode;

    @Column(name = "code", nullable = false, length = 30, updatable = false)
    private String code;

    /** 코드한글명 */
    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "name_en", length = 100)
    private String nameEn;

    /** 약어명 */
    @Column(name = "abbr_name", length = 50)
    private String abbrName;

    @Column(name = "abbr_name_en", length = 50)
    private String abbrNameEn;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    /** 참조1: 그룹마다 프로그램이 쓰는 추가 값. 발령구분은 처리 방식(GENERAL, LEAVE, RESIGN …) */
    @Column(name = "ref1", length = 100)
    private String ref1;

    @Column(name = "ref2", length = 100)
    private String ref2;

    @Column(name = "remark", length = 500)
    private String remark;

    @Convert(converter = YesNoConverter.class)
    @Column(name = "use_yn", nullable = false, length = 1)
    private boolean useYn;

    public static CommonCode create(UUID tenantId, String groupCode, String code, String name, String nameEn,
                                    String abbrName, String abbrNameEn, int sortOrder, String ref1, String ref2,
                                    String remark, boolean useYn) {
        CommonCode commonCode = new CommonCode();
        commonCode.tenantId = tenantId;
        commonCode.groupCode = groupCode;
        commonCode.code = code;
        commonCode.update(name, nameEn, abbrName, abbrNameEn, sortOrder, ref1, ref2, remark, useYn);
        return commonCode;
    }

    public void update(String name, String nameEn, String abbrName, String abbrNameEn, int sortOrder,
                       String ref1, String ref2, String remark, boolean useYn) {
        this.name = name;
        this.nameEn = nameEn;
        this.abbrName = abbrName;
        this.abbrNameEn = abbrNameEn;
        this.sortOrder = sortOrder;
        this.ref1 = ref1;
        this.ref2 = ref2;
        this.remark = remark;
        this.useYn = useYn;
    }

}

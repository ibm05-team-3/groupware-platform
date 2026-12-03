package com.goodlifecoder.groupware.element;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import com.goodlifecoder.groupware.common.YnConverter;
import com.goodlifecoder.groupware.common.entity.BaseTimeEntity;
/** 급여 항목의 기존 테이블 1:1 매핑. Hibernate validate용이며 쓰기는 테넌트/버전 조건 SQL로 수행한다. */
@Entity @Table(name="payroll_elements") @Getter @Setter
public class PayrollElement extends BaseTimeEntity {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) @Column(name="id") private Long id;
 @Column(name="tenant_id") private java.util.UUID tenantId;
 @Column(name="code") private String code;
 @Column(name="name") private String name;
 @Column(name="kind") private String kind;
 @Column(name="category") private String category;
 @Column(name="taxable_yn", columnDefinition="char(1)") @Convert(converter=YnConverter.class) private Boolean taxable;
 @Column(name="nontax_code") private String nontaxCode;
 @Column(name="nontax_limit", precision=15, scale=0) private java.math.BigDecimal nontaxLimit;
 @Column(name="calc_type") private String calcType;
 @Column(name="calc_rate", precision=7, scale=4) private java.math.BigDecimal calcRate;
 @Column(name="formula_text") private String formulaText;
 @Column(name="ordinary_wage_yn", columnDefinition="char(1)") @Convert(converter=YnConverter.class) private Boolean ordinaryWage;
 @Column(name="system_yn", columnDefinition="char(1)") @Convert(converter=YnConverter.class) private Boolean system;
 @Column(name="sort_order") private Integer sortOrder;
 @Column(name="remark") private String remark;
 @Column(name="use_yn", columnDefinition="char(1)") @Convert(converter=YnConverter.class) private Boolean use;
 @Version @Column(name="version") private Integer version;
}

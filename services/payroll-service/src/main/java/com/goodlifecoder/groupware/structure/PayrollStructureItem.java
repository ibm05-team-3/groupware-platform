package com.goodlifecoder.groupware.structure;

import com.goodlifecoder.groupware.common.YnConverter;
import com.goodlifecoder.groupware.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 체계에 포함된 지급·공제 항목의 테이블 매핑. Hibernate는 기존 스키마를 검증하고,
 * StructureRepository는 같은 테넌트의 체계·급여 항목 ID를 연결한다.
 */
@Entity
@Table(name = "payroll_structure_items")
@Getter
public class PayrollStructureItem extends BaseTimeEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long id;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "structure_id", nullable = false)
  private Long structureId;

  @Column(name = "element_id", nullable = false)
  private Long elementId;

  @Column(name = "default_amount", precision = 15)
  private BigDecimal defaultAmount;

  @Column(name = "default_rate", precision = 7, scale = 4)
  private BigDecimal defaultRate;

  @Column(name = "required_yn", columnDefinition = "char(1)", nullable = false)
  @JdbcTypeCode(SqlTypes.CHAR)
  @Convert(converter = YnConverter.class)
  private Boolean required;

  @Column(name = "sort_order", nullable = false)
  private Integer sortOrder;
}

package com.goodlifecoder.groupware.assignment;

import com.goodlifecoder.groupware.common.YnConverter;
import com.goodlifecoder.groupware.common.entity.BaseTimeEntity;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 직원 배정 및 이력의 기존 DDL 매핑. Hibernate가 검증하고 AssignmentRepository가 테넌트 조건 SQL로 저장한다. */
@Entity
@Table(name = "payroll_assignments")
@Getter
public class PayrollAssignment extends BaseTimeEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long id;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "employee_id", nullable = false)
  private Long employeeId;

  @Column(name = "structure_id", nullable = false)
  private Long structureId;

  @Column(name = "input_mode", length = 20, nullable = false)
  private String inputMode;

  @Column(name = "base_amount", precision = 15, scale = 0, nullable = false)
  private BigDecimal baseAmount;

  @Column(name = "start_date", nullable = false)
  private LocalDate startDate;

  @Column(name = "end_date")
  private LocalDate endDate;

  @Column(name = "tax_family_count", nullable = false)
  private Short taxFamilyCount;

  @Column(name = "tax_child_count", nullable = false)
  private Short taxChildCount;

  @Column(name = "withholding_rate", nullable = false)
  private Short withholdingRate;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Convert(converter = YnConverter.class)
  @Column(name = "pension_yn", columnDefinition = "char(1)", nullable = false)
  private Boolean pension;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Convert(converter = YnConverter.class)
  @Column(name = "health_yn", columnDefinition = "char(1)", nullable = false)
  private Boolean health;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Convert(converter = YnConverter.class)
  @Column(name = "employment_yn", columnDefinition = "char(1)", nullable = false)
  private Boolean employment;

  @Column(name = "insurance_acquired_date")
  private LocalDate insuranceAcquiredDate;

  @Column(name = "insurance_lost_date")
  private LocalDate insuranceLostDate;

  @Column(name = "remark", length = 500)
  private String remark;

  @Version
  @Column(name = "version", nullable = false)
  private Integer version;
}

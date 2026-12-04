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
import jakarta.persistence.Version;
import java.util.UUID;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 급여 체계 기본 설정의 테이블 매핑. Hibernate는 기존 스키마를 검증하고,
 * API 저장은 StructureRepository가 테넌트와 버전 조건을 붙여 처리한다.
 */
@Entity
@Table(name = "payroll_structures")
@Getter
public class PayrollStructure extends BaseTimeEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long id;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "name", length = 100, nullable = false)
  private String name;

  @Column(name = "pay_type", length = 20, nullable = false)
  private String payType;

  @Column(name = "annual_input_yn", columnDefinition = "char(1)", nullable = false)
  @JdbcTypeCode(SqlTypes.CHAR)
  @Convert(converter = YnConverter.class)
  private Boolean annualInput;

  @Column(name = "pay_day_rule", length = 30, nullable = false)
  private String payDayRule;

  @Column(name = "period_start_day", nullable = false)
  private Short periodStartDay;

  @Column(name = "attendance_mode", length = 20, nullable = false)
  private String attendanceMode;

  @Column(name = "payslip_footer", length = 500)
  private String payslipFooter;

  @Column(name = "remark", length = 500)
  private String remark;

  @Column(name = "use_yn", columnDefinition = "char(1)", nullable = false)
  @JdbcTypeCode(SqlTypes.CHAR)
  @Convert(converter = YnConverter.class)
  private Boolean use;

  @Version
  @Column(name = "version", nullable = false)
  private Integer version;
}

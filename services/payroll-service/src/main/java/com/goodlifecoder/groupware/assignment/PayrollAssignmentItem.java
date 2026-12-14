package com.goodlifecoder.groupware.assignment;

import com.goodlifecoder.groupware.common.entity.BaseTimeEntity;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.Getter;

/** 배정별 개인 추가·제외 항목의 기존 DDL 매핑. Hibernate가 검증하고 AssignmentRepository가 테넌트 조건 SQL로 저장한다. */
@Entity
@Table(name = "payroll_assignment_items")
@Getter
public class PayrollAssignmentItem extends BaseTimeEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long id;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "assignment_id", nullable = false)
  private Long assignmentId;

  @Column(name = "element_id", nullable = false)
  private Long elementId;

  @Column(name = "action", length = 10, nullable = false)
  private String action;

  @Column(name = "amount", precision = 15, scale = 0)
  private BigDecimal amount;
}

package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 직원 소속 = 어느 부서에서(department_id) 어떤 자리로(position_id) 언제부터 언제까지.
 *
 * 부서를 옮길 때마다 기존 행을 종료하고 새 행을 만들어 기간별 이력이 남는다.
 * end_date 가 null 이면 "현재" 소속. 이동·종료 시 행을 지우지 않고 end_date 를 채운다
 * → 과거 소속이 그대로 남아 "그 시점에 어느 부서였는지" 를 알 수 있다.
 * 주소속(MAIN) 은 현재 1개만 — 서비스가 지키고, PostgreSQL 부분 UNIQUE 인덱스가 한 번 더 막는다.
 */
@Getter
@Entity
@Table(name = "employee_assignments",
        indexes = {
                @Index(name = "idx_employee_assignments_tenant_employee", columnList = "tenant_id, employee_id"),
                @Index(name = "idx_employee_assignments_tenant_department", columnList = "tenant_id, department_id"),
                @Index(name = "idx_employee_assignments_tenant_position", columnList = "tenant_id, position_id")
        })
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmployeeAssignment extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private Long employeeId;

    @Column(name = "department_id", nullable = false)
    private Long departmentId;

    /** 직위 없는 팀원은 null */
    @Column(name = "position_id")
    private Long positionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "assign_type", nullable = false, length = 20)
    private AssignType assignType;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    public static EmployeeAssignment create(UUID tenantId, Long employeeId, Long departmentId, Long positionId,
                                            AssignType assignType, LocalDate startDate) {
        EmployeeAssignment assignment = new EmployeeAssignment();
        assignment.tenantId = tenantId;
        assignment.employeeId = employeeId;
        assignment.departmentId = departmentId;
        assignment.positionId = positionId;
        assignment.assignType = assignType;
        assignment.startDate = startDate;
        return assignment;
    }

    void end(LocalDate endDate) {
        this.endDate = endDate;
    }

    /** 발령 확정취소: 그 발령이 끝냈던 소속을 다시 현재 소속으로 */
    void reopen() {
        this.endDate = null;
    }

    public boolean isMain() {
        return assignType == AssignType.MAIN;
    }

    public boolean isCurrent() {
        return endDate == null;
    }
}

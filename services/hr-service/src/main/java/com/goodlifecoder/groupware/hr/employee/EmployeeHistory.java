package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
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
import org.hibernate.type.YesNoConverter;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 인사 이력. 변경 1건마다 1줄, 내용은 고치지 않는다.
 *
 * before/after 에 ID 와 함께 "그 당시 이름"(before_name, after_name)을 저장한다.
 * 나중에 부서명이 바뀌거나 부서가 사용 중지되어도 이력에는 발령 당시 이름이 그대로 보여야 하기 때문.
 * ID 가 가리키는 대상은 종류마다 다르다: 이동·입사·퇴사 = 부서 ID, 승진 = 직급 ID, 직무 변경 = 직무 ID.
 *
 * 발령 확정을 취소하면 이력을 지우지 않고 cancelled_yn = 'Y' 로 표시한다 (무엇이 취소됐는지도 기록으로 남김).
 */
@Getter
@Entity
@Table(name = "employee_histories",
        indexes = {
                @Index(name = "idx_employee_histories_tenant_employee",
                        columnList = "tenant_id, employee_id, effective_date"),
                @Index(name = "idx_employee_histories_tenant_appointment", columnList = "tenant_id, appointment_id")
        })
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmployeeHistory extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private Long employeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "history_type", nullable = false, length = 20, updatable = false)
    private HistoryType historyType;

    @Column(name = "before_id", updatable = false)
    private Long beforeId;

    @Column(name = "before_name", length = 200, updatable = false)
    private String beforeName;

    @Column(name = "after_id", updatable = false)
    private Long afterId;

    @Column(name = "after_name", length = 200, updatable = false)
    private String afterName;

    /** 발령일 (실제 적용되는 날). 등록한 시각은 created_at */
    @Column(name = "effective_date", nullable = false, updatable = false)
    private LocalDate effectiveDate;

    /** 이 변경을 만든 발령 (직원 등록 등 발령 없이 생긴 변경은 null) */
    @Column(name = "appointment_id", updatable = false)
    private Long appointmentId;

    /** 발령구분 코드·이름 (당시 이름 그대로) */
    @Column(name = "appointment_type_code", length = 30, updatable = false)
    private String appointmentTypeCode;

    @Column(name = "appointment_type_name", length = 100, updatable = false)
    private String appointmentTypeName;

    @Column(name = "memo", length = 1000, updatable = false)
    private String memo;

    @Convert(converter = YesNoConverter.class)
    @Column(name = "cancelled_yn", nullable = false, length = 1)
    private boolean cancelledYn;

    public static EmployeeHistory record(UUID tenantId, Long employeeId, HistoryType historyType,
                                         Long beforeId, String beforeName, Long afterId, String afterName,
                                         LocalDate effectiveDate, HistoryContext context) {
        EmployeeHistory history = new EmployeeHistory();
        history.tenantId = tenantId;
        history.employeeId = employeeId;
        history.historyType = historyType;
        history.beforeId = beforeId;
        history.beforeName = beforeName;
        history.afterId = afterId;
        history.afterName = afterName;
        history.effectiveDate = effectiveDate;
        history.appointmentId = context.appointmentId();
        history.appointmentTypeCode = context.appointmentTypeCode();
        history.appointmentTypeName = context.appointmentTypeName();
        history.memo = context.memo();
        history.cancelledYn = false;
        return history;
    }

    void cancel() {
        this.cancelledYn = true;
    }
}

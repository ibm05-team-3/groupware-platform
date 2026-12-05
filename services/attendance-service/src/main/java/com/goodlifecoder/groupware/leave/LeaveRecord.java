package com.goodlifecoder.groupware.leave;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Getter
@Table(name = "leave_record")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LeaveRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id  ;

    @Column(nullable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private Long empId;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private LeaveType leaveType;

    @Column(nullable = false)
    private LocalDate startDate;

    @Column(nullable = false)
    private  LocalDate endDate;

    @Column(nullable = false)
    private BigDecimal days;

    @Column(nullable = false)
    private  Long approvalDocumentId;

    public LeaveRecord(UUID tenantId, Long empId, LeaveType leaveType, LocalDate startDate,
                       LocalDate endDate, BigDecimal days, Long approvalDocumentId) {
        this.tenantId = tenantId;
        this.empId = empId;
        this.leaveType = leaveType;
        this.startDate = startDate;
        this.endDate = endDate;
        this.days = days;
        this.approvalDocumentId = approvalDocumentId;
    }
}

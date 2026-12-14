package com.goodlifecoder.groupware.hr.employee.record;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.UUID;

/** 경력사항 (입사 전 다른 회사 경력) */
@Getter
@Entity
@Table(name = "employee_careers",
        indexes = @Index(name = "idx_employee_careers_tenant_employee", columnList = "tenant_id, employee_id, use_yn"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmployeeCareer extends EmployeeRecord {

    @Column(name = "company_name", nullable = false, length = 100)
    private String companyName;

    @Column(name = "department_name", length = 100)
    private String departmentName;

    @Column(name = "position_name", length = 50)
    private String positionName;

    @Column(name = "duty", length = 200)
    private String duty;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "remark", length = 500)
    private String remark;

    public static EmployeeCareer create(UUID tenantId, Long employeeId) {
        EmployeeCareer career = new EmployeeCareer();
        career.assignOwner(tenantId, employeeId);
        return career;
    }

    public void update(String companyName, String departmentName, String positionName, String duty,
                       LocalDate startDate, LocalDate endDate, String remark) {
        this.companyName = companyName;
        this.departmentName = departmentName;
        this.positionName = positionName;
        this.duty = duty;
        this.startDate = startDate;
        this.endDate = endDate;
        this.remark = remark;
    }
}

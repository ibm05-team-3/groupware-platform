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

/** 자격면허 */
@Getter
@Entity
@Table(name = "employee_licenses",
        indexes = @Index(name = "idx_employee_licenses_tenant_employee", columnList = "tenant_id, employee_id, use_yn"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmployeeLicense extends EmployeeRecord {

    @Column(name = "license_name", nullable = false, length = 100)
    private String licenseName;

    @Column(name = "license_grade", length = 50)
    private String licenseGrade;

    @Column(name = "license_no", length = 50)
    private String licenseNo;

    /** 발급기관 */
    @Column(name = "issuer", length = 100)
    private String issuer;

    @Column(name = "acquired_date")
    private LocalDate acquiredDate;

    @Column(name = "remark", length = 500)
    private String remark;

    public static EmployeeLicense create(UUID tenantId, Long employeeId) {
        EmployeeLicense license = new EmployeeLicense();
        license.assignOwner(tenantId, employeeId);
        return license;
    }

    public void update(String licenseName, String licenseGrade, String licenseNo, String issuer,
                       LocalDate acquiredDate, String remark) {
        this.licenseName = licenseName;
        this.licenseGrade = licenseGrade;
        this.licenseNo = licenseNo;
        this.issuer = issuer;
        this.acquiredDate = acquiredDate;
        this.remark = remark;
    }
}

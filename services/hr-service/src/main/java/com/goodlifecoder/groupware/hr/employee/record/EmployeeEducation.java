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

/** 학력사항 */
@Getter
@Entity
@Table(name = "employee_educations",
        indexes = @Index(name = "idx_employee_educations_tenant_employee", columnList = "tenant_id, employee_id, use_yn"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmployeeEducation extends EmployeeRecord {

    @Column(name = "school_name", nullable = false, length = 100)
    private String schoolName;

    /** 공통코드 DEGREE (고졸·학사·석사 …) */
    @Column(name = "degree_code", length = 30)
    private String degreeCode;

    @Column(name = "major", length = 100)
    private String major;

    @Column(name = "admission_date")
    private LocalDate admissionDate;

    @Column(name = "graduation_date")
    private LocalDate graduationDate;

    /** 졸업·수료·중퇴·재학 */
    @Column(name = "graduation_status", length = 20)
    private String graduationStatus;

    @Column(name = "remark", length = 500)
    private String remark;

    public static EmployeeEducation create(UUID tenantId, Long employeeId) {
        EmployeeEducation education = new EmployeeEducation();
        education.assignOwner(tenantId, employeeId);
        return education;
    }

    public void update(String schoolName, String degreeCode, String major, LocalDate admissionDate,
                       LocalDate graduationDate, String graduationStatus, String remark) {
        this.schoolName = schoolName;
        this.degreeCode = degreeCode;
        this.major = major;
        this.admissionDate = admissionDate;
        this.graduationDate = graduationDate;
        this.graduationStatus = graduationStatus;
        this.remark = remark;
    }
}

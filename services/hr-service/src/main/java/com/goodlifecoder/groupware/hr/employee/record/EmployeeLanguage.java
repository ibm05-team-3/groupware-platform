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

/** 어학성적 */
@Getter
@Entity
@Table(name = "employee_languages",
        indexes = @Index(name = "idx_employee_languages_tenant_employee", columnList = "tenant_id, employee_id, use_yn"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmployeeLanguage extends EmployeeRecord {

    /** 공통코드 LANGUAGE */
    @Column(name = "language_code", nullable = false, length = 30)
    private String languageCode;

    /** 시험명 (TOEIC, OPIc …) */
    @Column(name = "test_name", nullable = false, length = 50)
    private String testName;

    @Column(name = "score", length = 20)
    private String score;

    @Column(name = "test_grade", length = 20)
    private String testGrade;

    @Column(name = "test_date")
    private LocalDate testDate;

    @Column(name = "expiry_date")
    private LocalDate expiryDate;

    @Column(name = "remark", length = 500)
    private String remark;

    public static EmployeeLanguage create(UUID tenantId, Long employeeId) {
        EmployeeLanguage language = new EmployeeLanguage();
        language.assignOwner(tenantId, employeeId);
        return language;
    }

    public void update(String languageCode, String testName, String score, String testGrade,
                       LocalDate testDate, LocalDate expiryDate, String remark) {
        this.languageCode = languageCode;
        this.testName = testName;
        this.score = score;
        this.testGrade = testGrade;
        this.testDate = testDate;
        this.expiryDate = expiryDate;
        this.remark = remark;
    }
}

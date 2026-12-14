package com.goodlifecoder.groupware.hr.employee.record;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.type.YesNoConverter;

import java.time.LocalDate;
import java.util.UUID;

/** 가족사항. 제3자 개인정보라 직원 퇴사 시 파기한다 (EmployeePersonnelService.resign) */
@Getter
@Entity
@Table(name = "employee_families",
        indexes = @Index(name = "idx_employee_families_tenant_employee", columnList = "tenant_id, employee_id, use_yn"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmployeeFamily extends EmployeeRecord {

    /** 공통코드 FAMILY_RELATION */
    @Column(name = "relation_code", nullable = false, length = 30)
    private String relationCode;

    @Column(name = "name", nullable = false, length = 50)
    private String name;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    @Convert(converter = YesNoConverter.class)
    @Column(name = "living_together_yn", nullable = false, length = 1)
    private boolean livingTogetherYn;

    /** 부양가족 여부 (연말정산·가족수당) */
    @Convert(converter = YesNoConverter.class)
    @Column(name = "dependent_yn", nullable = false, length = 1)
    private boolean dependentYn;

    @Column(name = "remark", length = 500)
    private String remark;

    public static EmployeeFamily create(UUID tenantId, Long employeeId) {
        EmployeeFamily family = new EmployeeFamily();
        family.assignOwner(tenantId, employeeId);
        return family;
    }

    public void update(String relationCode, String name, LocalDate birthDate, boolean livingTogetherYn,
                       boolean dependentYn, String remark) {
        this.relationCode = relationCode;
        this.name = name;
        this.birthDate = birthDate;
        this.livingTogetherYn = livingTogetherYn;
        this.dependentYn = dependentYn;
        this.remark = remark;
    }
}

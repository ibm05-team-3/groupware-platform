package com.goodlifecoder.groupware.hr.appointment;

import com.goodlifecoder.groupware.hr.common.entity.BaseTimeEntity;
import com.goodlifecoder.groupware.hr.employee.Employee;
import com.goodlifecoder.groupware.hr.employee.EmployeeAssignment;
import com.goodlifecoder.groupware.hr.employee.EmployeeStatus;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 발령 대상자 한 명 (발령목록 그리드 한 줄).
 *
 * target_* : 발령 후 값 (발령부서·발령직위·발령직급 …). 비어 있으면 "바꾸지 않음".
 * before_* : 확정하는 순간의 직원 상태 스냅샷. 확정취소 때 이 값으로 되돌리고,
 *            확정된 발령을 나중에 볼 때 "발령 전 부서" 를 보여주는 데도 쓴다.
 * ended/created_assignment_id : 확정 때 끝낸 소속·새로 만든 소속 (확정취소 때 되돌리기용).
 * hire_* : 채용 발령의 신규 직원 정보. 직원은 확정할 때 만들어지므로 그 전까지 employee_id 는 비어 있다.
 */
@Getter
@Entity
@Table(name = "appointment_items",
        indexes = {
                @Index(name = "idx_appointment_items_tenant_appointment", columnList = "tenant_id, appointment_id"),
                @Index(name = "idx_appointment_items_tenant_employee", columnList = "tenant_id, employee_id")
        })
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AppointmentItem extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "appointment_id", nullable = false, updatable = false)
    private Long appointmentId;

    /** 채용 발령은 확정 전까지 비어 있다 */
    @Column(name = "employee_id")
    private Long employeeId;

    // ---- 채용 발령: 새 직원 정보 (확정 때 이 값으로 직원을 만든다) ----
    @Column(name = "hire_emp_no", length = 30)
    private String hireEmpNo;

    @Column(name = "hire_name", length = 50)
    private String hireName;

    @Column(name = "hire_recruit_type_code", length = 30)
    private String hireRecruitTypeCode;

    @Column(name = "hire_date")
    private LocalDate hireDate;

    // ---- 발령 후 값 ----
    @Column(name = "target_department_id")
    private Long targetDepartmentId;

    @Column(name = "target_position_id")
    private Long targetPositionId;

    @Column(name = "target_grade_id")
    private Long targetGradeId;

    @Column(name = "target_job_id")
    private Long targetJobId;

    @Column(name = "target_employment_type_code", length = 30)
    private String targetEmploymentTypeCode;

    @Column(name = "target_job_family_code", length = 30)
    private String targetJobFamilyCode;


    @Column(name = "target_workplace_code", length = 30)
    private String targetWorkplaceCode;

    // ---- 발령 부가 정보 ----
    /** 종료일자 (파견·교육 등 기간이 있는 발령) */
    @Column(name = "end_date")
    private LocalDate endDate;

    /** 종료예정일자 */
    @Column(name = "expected_end_date")
    private LocalDate expectedEndDate;

    /** 급여지급율 % (휴직 중 급여 비율 등, 급여 서비스가 참고) */
    @Column(name = "pay_rate", precision = 5, scale = 2)
    private BigDecimal payRate;

    /** 근속제외여부 (휴직 기간을 근속에서 빼는지) */
    @Convert(converter = YesNoConverter.class)
    @Column(name = "exclude_service_yn", length = 1)
    private Boolean excludeServiceYn;

    /** 계약만료일자 (계약직) */
    @Column(name = "contract_end_date")
    private LocalDate contractEndDate;

    /** 발령사항 (발령 내용 문구) */
    @Column(name = "remark", length = 1000)
    private String remark;

    // ---- 확정 순간 스냅샷 ----
    @Column(name = "before_department_id")
    private Long beforeDepartmentId;

    @Column(name = "before_position_id")
    private Long beforePositionId;

    @Column(name = "before_grade_id")
    private Long beforeGradeId;

    @Column(name = "before_job_id")
    private Long beforeJobId;

    @Column(name = "before_employment_type_code", length = 30)
    private String beforeEmploymentTypeCode;

    @Column(name = "before_job_family_code", length = 30)
    private String beforeJobFamilyCode;


    @Column(name = "before_workplace_code", length = 30)
    private String beforeWorkplaceCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "before_status", length = 20)
    private EmployeeStatus beforeStatus;

    @Column(name = "ended_assignment_id")
    private Long endedAssignmentId;

    @Column(name = "created_assignment_id")
    private Long createdAssignmentId;

    public static AppointmentItem create(UUID tenantId, Long appointmentId, Long employeeId) {
        AppointmentItem item = new AppointmentItem();
        item.tenantId = tenantId;
        item.appointmentId = appointmentId;
        item.employeeId = employeeId;
        return item;
    }

    public void update(Long employeeId, Long targetDepartmentId, Long targetPositionId, Long targetGradeId,
                       Long targetJobId, String targetEmploymentTypeCode, String targetJobFamilyCode,
                       String targetWorkplaceCode, LocalDate endDate,
                       LocalDate expectedEndDate, BigDecimal payRate, Boolean excludeServiceYn,
                       LocalDate contractEndDate, String remark) {
        this.employeeId = employeeId;
        this.targetDepartmentId = targetDepartmentId;
        this.targetPositionId = targetPositionId;
        this.targetGradeId = targetGradeId;
        this.targetJobId = targetJobId;
        this.targetEmploymentTypeCode = targetEmploymentTypeCode;
        this.targetJobFamilyCode = targetJobFamilyCode;
        this.targetWorkplaceCode = targetWorkplaceCode;
        this.endDate = endDate;
        this.expectedEndDate = expectedEndDate;
        this.payRate = payRate;
        this.excludeServiceYn = excludeServiceYn;
        this.contractEndDate = contractEndDate;
        this.remark = remark;
    }

    /** 채용 발령 행의 새 직원 정보 */
    public void updateHire(String empNo, String name, String recruitTypeCode, LocalDate hireDate) {
        this.hireEmpNo = empNo;
        this.hireName = name;
        this.hireRecruitTypeCode = recruitTypeCode;
        this.hireDate = hireDate;
    }

    /** 채용 발령 대상자 행인지 (확정 후에도 사번이 남아 있다) */
    public boolean isHireRow() {
        return hireEmpNo != null;
    }

    /** 채용 확정: 만든 직원을 연결 / 채용 확정취소: 직원을 지우기 전에 연결을 끊는다 */
    void linkEmployee(Long employeeId) {
        this.employeeId = employeeId;
    }

    /** 확정 직전 직원 상태를 기록 */
    void recordBefore(Employee employee, EmployeeAssignment mainAssignment) {
        this.beforeDepartmentId = mainAssignment == null ? null : mainAssignment.getDepartmentId();
        this.beforePositionId = mainAssignment == null ? null : mainAssignment.getPositionId();
        this.beforeGradeId = employee.getGradeId();
        this.beforeJobId = employee.getJobId();
        this.beforeEmploymentTypeCode = employee.getEmploymentTypeCode();
        this.beforeJobFamilyCode = employee.getJobFamilyCode();
        this.beforeWorkplaceCode = employee.getWorkplaceCode();
        this.beforeStatus = employee.getStatus();
    }

    void recordAssignmentChange(Long endedAssignmentId, Long createdAssignmentId) {
        this.endedAssignmentId = endedAssignmentId;
        this.createdAssignmentId = createdAssignmentId;
    }

    /** 휴직·복직·퇴직 확정: 쓰지 않는 주발령정보가 (예전에 저장돼) 남아 있으면 비운다 → 인사카드 발령사항에 바뀐 것처럼 찍히지 않게 */
    void clearTargets() {
        this.targetDepartmentId = null;
        this.targetPositionId = null;
        this.targetGradeId = null;
        this.targetJobId = null;
        this.targetEmploymentTypeCode = null;
        this.targetJobFamilyCode = null;
        this.targetWorkplaceCode = null;
    }

    /** 확정취소 후 다시 작성중 상태로 */
    void clearConfirmResult() {
        this.beforeDepartmentId = null;
        this.beforePositionId = null;
        this.beforeGradeId = null;
        this.beforeJobId = null;
        this.beforeEmploymentTypeCode = null;
        this.beforeJobFamilyCode = null;
        this.beforeWorkplaceCode = null;
        this.beforeStatus = null;
        this.endedAssignmentId = null;
        this.createdAssignmentId = null;
    }
}

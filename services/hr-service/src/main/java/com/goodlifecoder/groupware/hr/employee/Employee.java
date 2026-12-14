package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 직원.
 * 부서·직위는 기간(시작·종료일)별 이력을 남기려고 여기 두지 않고 employee_assignments 에서 관리한다.
 * 직급·직무·직원구분 등은 사람당 하나라서 이 테이블에 둔다.
 *
 * 부서·직위·직급·근무상태는 이력이 남아야 하므로 발령 확정(EmployeePersonnelService)으로만 바뀐다.
 * 행을 지우지 않는다 (예외: 채용 확정취소는 방금 만든 직원이라 물리 삭제 — EmployeeService.deleteHired). 퇴사하면 status = RESIGNED 로 바꾸고 개인정보 묶음만 비운다
 * (급여·근태·결재 서비스가 직원 ID 를 참조하고, 퇴사자 정보를 5년 보관해야 하므로).
 */
@Getter
@Entity
// 바뀐 컬럼만 UPDATE: 기본(전체 컬럼)이면 사진 업로드 전에 읽은 기본사항 저장이 새 profile_image_key 를 옛 값으로 덮는다
@DynamicUpdate
@Table(name = "employees",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_employees_tenant_emp_no", columnNames = {"tenant_id", "emp_no"}),
                @UniqueConstraint(name = "uq_employees_tenant_user", columnNames = {"tenant_id", "user_id"})
        },
        indexes = {
                @Index(name = "idx_employees_tenant_status", columnList = "tenant_id, status"),
                @Index(name = "idx_employees_tenant_grade", columnList = "tenant_id, grade_id"),
                @Index(name = "idx_employees_tenant_job", columnList = "tenant_id, job_id")
        })
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Employee extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /**
     * IAM(user-service) 회원 id = 토큰의 sub. 계정이 없거나 아직 연결 안 된 직원이 있어 NULL 허용.
     * users 는 다른 서비스 테이블이라 FK 없음. 회사 안에서 한 회원 = 한 직원(UNIQUE). 퇴사하면 비워서 재입사 때 새 직원 행에 다시 연결할 수 있다.
     */
    @Column(name = "user_id")
    private UUID userId;

    /** 사번. 규칙은 추후 확정 → 지금은 입력값을 그대로 쓰고 테넌트 안 중복만 막는다 */
    // 아래 세 칸은 퇴사 보관 기간(5년)이 지나면 비운다 (purgeAfterRetention). 그 전에는 항상 값이 있다
    @Column(name = "emp_no", length = 30)
    private String empNo;

    @Column(name = "name", length = 50)
    private String name;

    @Column(name = "name_en", length = 100)
    private String nameEn;

    @Column(name = "name_hanja", length = 50)
    private String nameHanja;

    @Column(name = "hire_date")
    private LocalDate hireDate;

    @Column(name = "resign_date")
    private LocalDate resignDate;

    @Column(name = "grade_id")
    private Long gradeId;

    @Column(name = "job_id")
    private Long jobId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private EmployeeStatus status;

    // ---- 공통코드 값 ----
    /** 직원구분 (임원·정규직·계약직) */
    @Column(name = "employment_type_code", length = 30)
    private String employmentTypeCode;

    /** 직종 */
    @Column(name = "job_family_code", length = 30)
    private String jobFamilyCode;


    /** 채용방법 */
    @Column(name = "recruit_type_code", length = 30)
    private String recruitTypeCode;

    /** 사업장 */
    @Column(name = "workplace_code", length = 30)
    private String workplaceCode;

    // ---- 회사 업무 정보 (퇴사 후에도 남김) ----
    /** 사내번호(내선) */
    @Column(name = "extension_no", length = 20)
    private String extensionNo;

    /** 담당업무 */
    @Column(name = "duty", length = 200)
    private String duty;

    @Column(name = "remark", length = 500)
    private String remark;

    /** 오브젝트 스토리지(Garage / S3) 의 파일 키. 이미지 자체는 DB 에 넣지 않는다 */
    @Column(name = "profile_image_key", length = 255)
    private String profileImageKey;

    /** 개인정보 묶음: 퇴사 시 통째로 비운다 */
    @Embedded
    private EmployeePersonalInfo personalInfo;

    public static Employee create(UUID tenantId, String empNo, String name, LocalDate hireDate,
                                  Long gradeId, Long jobId, String employmentTypeCode, String jobFamilyCode,
                                  String recruitTypeCode, String workplaceCode) {
        Employee employee = new Employee();
        employee.tenantId = tenantId;
        employee.empNo = empNo;
        employee.hireDate = hireDate;
        employee.gradeId = gradeId;
        employee.status = EmployeeStatus.ACTIVE;
        employee.personalInfo = EmployeePersonalInfo.empty();
        employee.updateBasic(name, jobId, employmentTypeCode, jobFamilyCode, recruitTypeCode, workplaceCode);
        return employee;
    }

    /** 모든 개인정보 컬럼이 NULL 이면 JPA 가 묶음을 null 로 읽으므로 빈 묶음으로 바꿔 돌려준다 */
    public EmployeePersonalInfo getPersonalInfo() {
        return personalInfo == null ? EmployeePersonalInfo.empty() : personalInfo;
    }

    /** 등록 때 기본사항/재직정보. 등록 뒤에는 인사정보에서 고칠 수 없고(2026-12-02), 직무·직원구분 등은 발령으로만 바뀐다 */
    private void updateBasic(String name, Long jobId, String employmentTypeCode, String jobFamilyCode,
                            String recruitTypeCode, String workplaceCode) {
        this.name = name;
        this.jobId = jobId;
        this.employmentTypeCode = employmentTypeCode;
        this.jobFamilyCode = jobFamilyCode;
        this.recruitTypeCode = recruitTypeCode;
        this.workplaceCode = workplaceCode;
    }

    /** 인사정보 '인적사항 저장' */
    public void updatePersonal(String nameEn, String nameHanja, String extensionNo, String duty, String remark,
                               EmployeePersonalInfo personalInfo) {
        this.nameEn = nameEn;
        this.nameHanja = nameHanja;
        this.extensionNo = extensionNo;
        this.duty = duty;
        this.remark = remark;
        this.personalInfo = personalInfo;
    }

    // ---- 발령 확정으로만 호출 (EmployeePersonnelService) ----

    void changeGrade(Long gradeId) {
        this.gradeId = gradeId;
    }

    void changeJob(Long jobId) {
        this.jobId = jobId;
    }

    void changeWorkCodes(String employmentTypeCode, String jobFamilyCode, String workplaceCode) {
        this.employmentTypeCode = employmentTypeCode;
        this.jobFamilyCode = jobFamilyCode;
        this.workplaceCode = workplaceCode;
    }

    void startLeave() {
        this.status = EmployeeStatus.ON_LEAVE;
    }

    void returnToWork() {
        this.status = EmployeeStatus.ACTIVE;
    }

    /**
     * 퇴사 처리. 개인정보 묶음과 사진은 비우고
     * 사번·이름·입퇴사일·직급·이력은 남긴다 (현업 확인: 퇴사자 정보 5년 보관, 개인정보 제외).
     */
    void resign(LocalDate resignDate) {
        this.status = EmployeeStatus.RESIGNED;
        this.resignDate = resignDate;
        this.personalInfo = EmployeePersonalInfo.empty();
        this.profileImageKey = null;
        this.userId = null; // 계정 연결 해제 (멤버십은 user-service 가 끊는다)
    }

    /**
     * 퇴사 보관 기간이 지난 직원 정리 (팀 답 Q7: 직원 id 만 남기고 모두 비움 — 다른 서비스가 직원 id 를 참조하므로 행은 남긴다).
     * 회사 구분(tenant_id)과 상태 RESIGNED 는 남긴다: 없으면 회사 격리·퇴사자 목록 제외가 깨진다.
     * resignDate 도 비우므로 다음 배치에서 다시 고르지 않는다.
     */
    void purgeAfterRetention() {
        this.userId = null;
        this.empNo = null;
        this.name = null;
        this.nameEn = null;
        this.nameHanja = null;
        this.hireDate = null;
        this.resignDate = null;
        this.gradeId = null;
        this.jobId = null;
        this.employmentTypeCode = null;
        this.jobFamilyCode = null;
        this.recruitTypeCode = null;
        this.workplaceCode = null;
        this.extensionNo = null;
        this.duty = null;
        this.remark = null;
        this.profileImageKey = null;
        this.personalInfo = EmployeePersonalInfo.empty();
    }

    /** 로그인 계정 연결(null 이면 해제). 초대 직원 등록·관리자 연결·해제·퇴사에서 쓴다. 연결 검사(비어 있는지·퇴사자인지·중복)는 EmployeeService.linkUser */
    void linkUser(UUID userId) {
        this.userId = userId;
    }

    /** 발령 확정취소: 확정 전 상태로 되돌림 (퇴사 발령은 개인정보를 이미 비워 되돌릴 수 없으므로 제외) */
    void restore(Long gradeId, Long jobId, String employmentTypeCode, String jobFamilyCode, String workplaceCode, EmployeeStatus status) {
        this.gradeId = gradeId;
        this.jobId = jobId;
        changeWorkCodes(employmentTypeCode, jobFamilyCode, workplaceCode);
        this.status = status;
    }

    public void changeProfileImage(String profileImageKey) {
        this.profileImageKey = profileImageKey;
    }

    public boolean isResigned() {
        return status == EmployeeStatus.RESIGNED;
    }
}

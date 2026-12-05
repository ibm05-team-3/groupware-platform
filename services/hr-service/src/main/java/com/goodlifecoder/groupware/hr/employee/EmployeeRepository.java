package com.goodlifecoder.groupware.hr.employee;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 모든 조회에 tenantId 조건.
 * 목록 검색은 조건이 선택적이라 Specification(동적 조건)으로 만든다 — EmployeeService.searchCondition 참고.
 * 그 Specification 에도 tenant_id 조건이 항상 첫 번째로 들어간다.
 */
public interface EmployeeRepository extends JpaRepository<Employee, Long>, JpaSpecificationExecutor<Employee> {

    Optional<Employee> findByIdAndTenantId(Long id, UUID tenantId);

    /** 직원 행을 바꾸는 요청용 (SELECT ... FOR UPDATE): 동시에 바꾸는 요청은 앞 요청이 커밋할 때까지 기다렸다가 최신 값을 읽는다 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Employee> findWithLockByIdAndTenantId(Long id, UUID tenantId);

    /** IAM 회원 id(토큰 sub)에 연결된 직원 (uq_employees_tenant_user 로 회사당 최대 1명) */
    Optional<Employee> findByTenantIdAndUserId(UUID tenantId, UUID userId);

    /** 같은 조회의 id 만: 행을 잠그기 전에 엔티티를 영속성 컨텍스트에 올리지 않으려고 (EmployeeService.registerInvitedUser) */
    @Query("select e.id from Employee e where e.tenantId = :tenantId and e.userId = :userId")
    Optional<Long> findIdByTenantIdAndUserId(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId);

    /** 발령 대상자·부서장처럼 여러 직원을 한 번에 (N+1 방지) */
    List<Employee> findAllByTenantIdAndIdIn(UUID tenantId, Collection<Long> ids);

    boolean existsByTenantIdAndEmpNo(UUID tenantId, String empNo);

    /**
     * 보관 기간 지난 퇴사자가 있는 회사 목록. 배치가 회사 하나씩 돌기 위한 것이라 테넌트 조건이 없다
     * (회사 데이터는 읽지 않고 tenant_id 만 고른다. 실제 정리는 회사별로 TenantContext 안에서)
     */
    @Query("select distinct e.tenantId from Employee e where e.status = :status and e.resignDate <= :cutoff")
    List<UUID> findTenantIdsByStatusAndResignDateOnOrBefore(@Param("status") EmployeeStatus status,
                                                            @Param("cutoff") LocalDate cutoff);

    List<Employee> findAllByTenantIdAndStatusAndResignDateLessThanEqual(UUID tenantId, EmployeeStatus status, LocalDate cutoff);

    /** 채용 발령의 다음 사번 계산용 */
    @Query("select e.empNo from Employee e where e.tenantId = :tenantId")
    List<String> findEmpNosByTenantId(@Param("tenantId") UUID tenantId);

    /** 직급 사용 중지 가능 여부 확인용 (퇴사자는 제외) */
    boolean existsByTenantIdAndGradeIdAndStatusNot(UUID tenantId, Long gradeId, EmployeeStatus status);

    /** 직무 사용 중지 가능 여부 확인용 (퇴사자는 제외) */
    boolean existsByTenantIdAndJobIdAndStatusNot(UUID tenantId, Long jobId, EmployeeStatus status);

    // 공통코드 삭제·사용 중지 가능 여부 확인용 (퇴사자는 제외)
    boolean existsByTenantIdAndEmploymentTypeCodeAndStatusNot(UUID tenantId, String code, EmployeeStatus status);

    boolean existsByTenantIdAndJobFamilyCodeAndStatusNot(UUID tenantId, String code, EmployeeStatus status);

    boolean existsByTenantIdAndRecruitTypeCodeAndStatusNot(UUID tenantId, String code, EmployeeStatus status);

    boolean existsByTenantIdAndWorkplaceCodeAndStatusNot(UUID tenantId, String code, EmployeeStatus status);

    boolean existsByTenantIdAndPersonalInfo_EducationLevelCodeAndStatusNot(UUID tenantId, String code, EmployeeStatus status);
}

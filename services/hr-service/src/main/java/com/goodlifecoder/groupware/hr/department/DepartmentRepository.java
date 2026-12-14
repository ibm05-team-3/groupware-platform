package com.goodlifecoder.groupware.hr.department;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 모든 메서드에 tenantId 가 들어간다 (팀 규칙: 테넌트 조건 없는 조회 금지).
 * 그래서 JpaRepository 기본 메서드 findById / findAll 은 쓰지 않는다.
 */
public interface DepartmentRepository extends JpaRepository<Department, Long> {

    Optional<Department> findByIdAndTenantId(Long id, UUID tenantId);

    Optional<Department> findByIdAndTenantIdAndUseYn(Long id, UUID tenantId, boolean useYn);

    /** 사용 중지된 부서 포함. 화면 목록용, 등록 순서 (코드 순이면 숫자 코드로 새로 만든 부서가 회사보다 위로 올라감) */
    List<Department> findAllByTenantIdOrderByIdAsc(UUID tenantId);

    List<Department> findAllByTenantId(UUID tenantId);

    boolean existsByTenantIdAndCode(UUID tenantId, String code);

    // ---- 부서 물리삭제 가능 여부 (참조하는 행이 있으면 FK 때문에 지울 수 없다) ----
    List<Department> findAllByTenantIdAndParentDepartmentId(UUID tenantId, Long parentDepartmentId);

    List<Department> findAllByTenantIdAndDelegatedDepartmentId(UUID tenantId, Long delegatedDepartmentId);

    /** 발령 대상자의 발령부서·발령 전 부서 */
    @Query("select count(i) > 0 from AppointmentItem i where i.tenantId = :tenantId"
            + " and (i.targetDepartmentId = :departmentId or i.beforeDepartmentId = :departmentId)")
    boolean usedByAppointment(@Param("tenantId") UUID tenantId, @Param("departmentId") Long departmentId);

    /** 조직도(확정·미확정)의 부서·상위부서 */
    @Query("select count(i) > 0 from OrgChartItem i where i.tenantId = :tenantId"
            + " and (i.departmentId = :departmentId or i.parentDepartmentId = :departmentId)")
    boolean usedByOrgChart(@Param("tenantId") UUID tenantId, @Param("departmentId") Long departmentId);

    /** 채용 확정취소 가능 여부 (부서장인 직원은 지울 수 없다) */
    boolean existsByTenantIdAndHeadEmployeeId(UUID tenantId, Long headEmployeeId);

    boolean existsByTenantIdAndCodeAndIdNot(UUID tenantId, String code, Long id);
}

package com.goodlifecoder.groupware.hr.employee;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 소속. "EndDateIsNull" = 현재 소속 */
public interface EmployeeAssignmentRepository extends JpaRepository<EmployeeAssignment, Long> {

    Optional<EmployeeAssignment> findByIdAndTenantId(Long id, UUID tenantId);

    List<EmployeeAssignment> findAllByTenantIdAndEmployeeIdAndEndDateIsNull(UUID tenantId, Long employeeId);

    Optional<EmployeeAssignment> findByTenantIdAndEmployeeIdAndAssignTypeAndEndDateIsNull(
            UUID tenantId, Long employeeId, AssignType assignType);

    /** 직원 목록·발령 화면: 여러 직원의 주소속을 쿼리 한 번으로 가져온다 (직원마다 조회하면 N+1) */
    List<EmployeeAssignment> findAllByTenantIdAndEmployeeIdInAndAssignTypeAndEndDateIsNull(
            UUID tenantId, Collection<Long> employeeIds, AssignType assignType);

    /** 채용 확정취소 때 직원과 함께 지울 소속 */
    List<EmployeeAssignment> findAllByTenantIdAndEmployeeId(UUID tenantId, Long employeeId);

    /** 부서 물리삭제 가능 여부 (끝난 소속 이력도 부서를 참조한다) */
    boolean existsByTenantIdAndDepartmentId(UUID tenantId, Long departmentId);

    /** 부서 사용 중지 가능 여부 확인용 */
    boolean existsByTenantIdAndDepartmentIdAndEndDateIsNull(UUID tenantId, Long departmentId);

    /** 직위 사용 중지 가능 여부 확인용 */
    boolean existsByTenantIdAndPositionIdAndEndDateIsNull(UUID tenantId, Long positionId);
}

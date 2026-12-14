package com.goodlifecoder.groupware.hr.employee.record;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 탭별 Repository 의 공통 메서드. 모든 조회에 tenantId + employeeId 조건,
 * 화면에서 쓰는 조회는 use_yn = 'Y' 인 행만 (행삭제는 물리삭제).
 */
@NoRepositoryBean
public interface EmployeeRecordRepository<E extends EmployeeRecord> extends JpaRepository<E, Long> {

    List<E> findAllByTenantIdAndEmployeeIdAndUseYnTrueOrderByIdAsc(UUID tenantId, Long employeeId);

    Optional<E> findByIdAndTenantIdAndEmployeeIdAndUseYnTrue(Long id, UUID tenantId, Long employeeId);

    /** 채용 확정취소 가능 여부 (사용여부와 상관없이 행이 하나라도 있으면 직원을 지울 수 없다) */
    boolean existsByTenantIdAndEmployeeId(UUID tenantId, Long employeeId);

    /** 그 직원의 행 전부 (사용여부 상관없이). 퇴사 시 가족사항 파기, 보관 기간 지난 퇴사자의 인적 기록 삭제 */
    void deleteAllByTenantIdAndEmployeeId(UUID tenantId, Long employeeId);
}

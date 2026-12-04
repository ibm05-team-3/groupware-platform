package com.goodlifecoder.groupware.hr.employee;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface EmployeeHistoryRepository extends JpaRepository<EmployeeHistory, Long> {

    /** 최근 발령부터. 같은 날짜면 나중에 등록한 것부터. 취소된 이력은 제외 */
    List<EmployeeHistory> findAllByTenantIdAndEmployeeIdAndCancelledYnOrderByEffectiveDateDescIdDesc(
            UUID tenantId, Long employeeId, boolean cancelledYn);

    /** 휴직 기간 계산용: 여러 직원의 휴직·복직·퇴사 이력을 직원별·날짜순으로 (EmployeeLookupService.leavePeriods) */
    List<EmployeeHistory> findAllByTenantIdAndEmployeeIdInAndHistoryTypeInAndCancelledYnOrderByEmployeeIdAscEffectiveDateAscIdAsc(
            UUID tenantId, Collection<Long> employeeIds, Collection<HistoryType> historyTypes, boolean cancelledYn);

    /** 채용 확정취소 때 직원과 함께 지울 이력 */
    List<EmployeeHistory> findAllByTenantIdAndEmployeeId(UUID tenantId, Long employeeId);

    /** 발령 확정취소 때 그 발령이 남긴 이력 찾기 */
    List<EmployeeHistory> findAllByTenantIdAndAppointmentIdAndCancelledYn(UUID tenantId, Long appointmentId, boolean cancelledYn);
}

package com.goodlifecoder.groupware.leave;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface LeaveRepository extends JpaRepository<LeaveRecord, Long> {

    // 기간이 [from, to] 와 하루라도 겹치는 휴가: start <= to AND end >= from
    List<LeaveRecord> findByTenantIdAndEmpIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
            UUID tenantId, Long empId, LocalDate to, LocalDate from);
    boolean existsByTenantIdAndApprovalDocumentId(UUID tenantId, Long approvalDocumentId);
}

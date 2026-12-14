package com.goodlifecoder.groupware.leave;

import org.springframework.cglib.core.Local;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface LeaveRepository extends JpaRepository<LeaveRecord, Long> {

    // 기간이 [from, to] 와 하루라도 겹치는 휴가: start <= to AND end >= from
    List<LeaveRecord> findByTenantIdAndEmpIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
            UUID tenantId, Long empId, LocalDate to, LocalDate from);

    List<LeaveRecord>findByTenantIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
            UUID tenantId, LocalDate to, LocalDate from);
    List<LeaveRecord> findByTenantIdAndEmpIdAndStartDateBetweenOrderByStartDate(
            UUID tenantId, Long empId, LocalDate from, LocalDate to);


    boolean existsByTenantIdAndApprovalDocumentId(UUID tenantId, Long approvalDocumentId);

    @Query("""
            select coalesce(sum(lr.days), 0) from LeaveRecord lr
            where lr.tenantId = :tenantId and lr.empId = :empId
                        and lr.leaveType in :types
                        and lr.startDate between :from and :to
            """)
    BigDecimal sumDays(UUID tenantId, Long empId, Collection<LeaveType> types,
                        LocalDate from, LocalDate to);
}



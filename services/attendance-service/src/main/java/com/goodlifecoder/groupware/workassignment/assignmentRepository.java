package com.goodlifecoder.groupware.workassignment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface assignmentRepository extends JpaRepository<WorkAssignment, Long> {

    /* 그 날짜에 유효한 배정의 근무유형. 개인(EMPLOYEE) 배정이 먼저, 없으면 회사(COMPANY) 기본 */
    @Query("""
            select a.workTypeId from WorkAssignment a
            where a.tenantId = :tenantId
              and (a.targetId = :empId or a.targetId is null)
              and a.startDate <= :date and (a.endDate is null or a.endDate >= :date)
            order by a.targetId desc nulls last""")
    List<Long> findWorkTypeIds(UUID tenantId, Long empId, LocalDate date);
}

package com.goodlifecoder.groupware.hr.appointment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 발령 대상자. 모든 조회에 tenantId 조건 (JPQL 에도 직접 넣는다) */
public interface AppointmentItemRepository extends JpaRepository<AppointmentItem, Long> {

    List<AppointmentItem> findAllByTenantIdAndAppointmentIdOrderByIdAsc(UUID tenantId, Long appointmentId);

    Optional<AppointmentItem> findByIdAndTenantIdAndAppointmentId(Long id, UUID tenantId, Long appointmentId);

    List<AppointmentItem> findAllByTenantIdAndEmployeeId(UUID tenantId, Long employeeId);

    List<AppointmentItem> findAllByTenantIdAndAppointmentIdIn(UUID tenantId, Collection<Long> appointmentIds);

    /** 확정 전 채용 대상자에 적어 둔 사번 (다음 사번 계산·중복 검사용. 확정되면 직원 사번이 된다) */
    @Query("select i.hireEmpNo from AppointmentItem i where i.tenantId = :tenantId and i.employeeId is null and i.hireEmpNo is not null")
    List<String> findPendingHireEmpNos(@Param("tenantId") UUID tenantId);

    /** 확정 전 채용 대상자 중 이 사번들을 쓰는 행 (저장 전 사번 중복 검사용) */
    List<AppointmentItem> findAllByTenantIdAndHireEmpNoInAndEmployeeIdIsNull(UUID tenantId, Collection<String> hireEmpNos);

    /**
     * 확정취소 가능 여부: 이 발령보다 나중에 확정된 다른 발령에 같은 직원이 있으면 취소할 수 없다
     * (나중 발령이 이 발령의 결과 위에 쌓여 있으므로 중간 것만 되돌리면 데이터가 꼬인다).
     */
    @Query("""
            select count(i) from AppointmentItem i, Appointment a
             where a.id = i.appointmentId
               and a.tenantId = :tenantId and i.tenantId = :tenantId
               and i.employeeId in :employeeIds
               and a.id <> :appointmentId
               and a.status = :confirmed
               and a.confirmedAt > :confirmedAt
            """)
    long countLaterConfirmed(@Param("tenantId") UUID tenantId,
                             @Param("employeeIds") Collection<Long> employeeIds,
                             @Param("appointmentId") Long appointmentId,
                             @Param("confirmed") AppointmentStatus confirmed,
                             @Param("confirmedAt") OffsetDateTime confirmedAt);
}

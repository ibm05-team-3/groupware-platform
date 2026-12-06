package com.goodlifecoder.groupware.hr.appointment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 모든 조회에 tenantId 조건 */
public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

    Optional<Appointment> findByIdAndTenantIdAndUseYn(Long id, UUID tenantId, boolean useYn);

    /**
     * 확정·확정취소·저장·삭제용: 발령 행을 잠그고 읽는다 (SELECT … FOR UPDATE).
     * 같은 발령에 대한 두 번째 요청은 첫 요청이 끝날 때까지 기다렸다가 바뀐 상태(이미 확정 등)를 보고 거절된다
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Appointment a where a.id = :id and a.tenantId = :tenantId and a.useYn = true")
    Optional<Appointment> findForUpdate(@Param("id") Long id, @Param("tenantId") UUID tenantId);

    /** 발령기간 조회 (최근 발령부터) */
    List<Appointment> findAllByTenantIdAndUseYnAndAppointmentDateBetweenOrderByAppointmentDateDescDocNoDesc(
            UUID tenantId, boolean useYn, LocalDate from, LocalDate to);

    List<Appointment> findAllByTenantIdAndIdIn(UUID tenantId, Collection<Long> ids);

    /** 문서번호 채번: 올해 번호 중 가장 큰 것 */
    Optional<Appointment> findTopByTenantIdAndDocNoStartingWithOrderByDocNoDesc(UUID tenantId, String prefix);

    /** 발령구분 공통코드 삭제·사용 중지 가능 여부 확인용 */
    boolean existsByTenantIdAndAppointmentTypeCodeAndStatus(UUID tenantId, String appointmentTypeCode, AppointmentStatus status);
}

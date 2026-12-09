package com.goodlifecoder.groupware.attendancerecord;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RecordRepository extends JpaRepository<AttendanceRecord, Long> {

    boolean existsByTenantIdAndEmpIdAndWorkDate(UUID tenantId, Long empId, LocalDate workDate);

    List<AttendanceRecord> findByTenantIdAndEmpIdAndWorkDateBetween(UUID tenantId, Long empId, LocalDate start, LocalDate end);

    Optional<AttendanceRecord> findByTenantIdAndEmpIdAndWorkDate(UUID tenantId, Long empId, LocalDate workDate);

    List<AttendanceRecord> findByTenantIdAndEmpIdInAndWorkDateBetween(UUID tenantId, java.util.Collection<Long> empIds, LocalDate start, LocalDate end);

    List<AttendanceRecord> findByTenantIdAndWorkDateBetween (UUID tenantId, LocalDate start, LocalDate end);

}

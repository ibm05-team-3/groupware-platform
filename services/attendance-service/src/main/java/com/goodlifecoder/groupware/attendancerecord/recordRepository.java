package com.goodlifecoder.groupware.attendancerecord;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface recordRepository extends JpaRepository<AttendanceRecord, Long> {

    boolean existsByTenantIdAndEmpIdAndWorkDate(UUID tenantId, Long empId, LocalDate workDate);

    Optional<AttendanceRecord> findByTenantIdAndEmpIdAndWorkDate(UUID tenantId, Long empId, LocalDate workDate);
}

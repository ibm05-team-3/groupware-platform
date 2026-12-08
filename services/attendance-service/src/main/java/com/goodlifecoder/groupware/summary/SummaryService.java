package com.goodlifecoder.groupware.summary;

import com.goodlifecoder.groupware.attendancerecord.AttendanceRecord;
import com.goodlifecoder.groupware.attendancerecord.RecordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.function.ToIntFunction;

/* 퇴근까지 찍힌 기록만 합산. 토요일(휴무일) 근무는 연장에 합침 */
@Service
@RequiredArgsConstructor
public class SummaryService {

    private final RecordRepository records;

    public List<PeriodSummary> period(UUID tenantId, LocalDate from, LocalDate to, List<Long> empIds) {
        Map<Long, List<AttendanceRecord>> byEmp = new TreeMap<>();
        for (AttendanceRecord r : records.findByTenantIdAndEmpIdInAndWorkDateBetween(tenantId, empIds, from, to))
            if (r.getClockOutAt() != null) byEmp.computeIfAbsent(r.getEmpId(), k -> new ArrayList<>()).add(r);

        return byEmp.entrySet().stream().map(e -> {
            List<AttendanceRecord> rs = e.getValue();
            return new PeriodSummary(e.getKey(), BigDecimal.valueOf(rs.size()),
                    hours(rs, AttendanceRecord::getRegularMinutes),
                    hours(rs, r -> r.getOvertimeMinutes() + r.getRestDayMinutes()),
                    hours(rs, AttendanceRecord::getHolidayMinutes));
        }).toList();
    }

    private static BigDecimal hours(List<AttendanceRecord> rs, ToIntFunction<AttendanceRecord> minutes) {
        int sum = rs.stream().mapToInt(minutes).sum();
        return BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    }
}

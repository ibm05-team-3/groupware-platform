package com.goodlifecoder.groupware.dashboard;

import com.goodlifecoder.groupware.attendancerecord.AttendanceRecord;
import com.goodlifecoder.groupware.attendancerecord.RecordRepository;
import com.goodlifecoder.groupware.attendancerecord.Status;
import com.goodlifecoder.groupware.common.client.HrClient;
import com.goodlifecoder.groupware.holiday.CompanyHoliday;
import com.goodlifecoder.groupware.holiday.HolidayRepository;
import com.goodlifecoder.groupware.leave.LeaveRecord;
import com.goodlifecoder.groupware.leave.LeaveRepository;
import com.goodlifecoder.groupware.leave.LeaveType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.*;
import java.util.*;

import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private final HrClient hrClient;
    private final RecordRepository records;
    private final LeaveRepository leaves;
    private final HolidayRepository holidays;
    private final Clock clock;

    public DashboardToday today(UUID tenantId) {
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(KST));
        LocalDate today = now.toLocalDate();
        boolean holiday = today.getDayOfWeek().getValue() >= 6 || holidays.existsByTenantIdAndHolidayDate(tenantId, today);

        Set<Long> leaveIds = leaves.findByTenantIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(tenantId, today, today)
                .stream().filter(l -> l.getLeaveType() != LeaveType.HALF_AM && l.getLeaveType() != LeaveType.HALF_PM)
                .map(LeaveRecord::getEmpId).collect(toSet());
        Map<Long, AttendanceRecord> rec = records.findByTenantIdAndWorkDateBetween(tenantId, today, today)
                .stream().filter(r -> r.getClockInAt() != null).collect(toMap(AttendanceRecord::getEmpId, r -> r));

        Map<String, int[]> dept = new LinkedHashMap<>();   // 부서명 → [재직, 출근, 휴가, 대상]
        int present = 0, late = 0, onLeave = 0, target = 0;
        List<HrClient.Employee> emps = hrClient.allOn(today);
        for (HrClient.Employee e : emps) {
            int[] d = dept.computeIfAbsent(Objects.requireNonNullElse(e.departmentName(), "미지정"), k -> new int[4]);
            d[0]++;
            AttendanceRecord r = rec.get(e.id());
            if (r != null) {
                present++; d[1]++;
                if (r.getStatus() == Status.LATE || r.getStatus() == Status.LATE_AND_EARLY) late++;
            }
            if (leaveIds.contains(e.id())) { onLeave++; d[2]++; }
            else if (!holiday && !Boolean.TRUE.equals(e.onLeave())) { target++; d[3]++; }
        }

        List<DashboardToday.Dept> depts = dept.entrySet().stream().map(x -> new DashboardToday.Dept(
                x.getKey(), x.getValue()[0], x.getValue()[1], x.getValue()[2], Math.max(0, x.getValue()[3] - x.getValue()[1]))).toList();

        int headcount = dept.values().stream().mapToInt(d -> d[0]).sum();
        return new DashboardToday(today, now.toOffsetDateTime(), headcount, target, present, late,
                Math.max(0, target - present), onLeave, depts, daily(tenantId, today, emps));
    }

    /* 최근 7일(오늘 포함) 출근 인원과 출근 대상. 재직·휴직은 오늘 기준 목록으로 계산한다 */
    private List<DashboardToday.Day> daily(UUID tenantId, LocalDate today, List<HrClient.Employee> emps) {
        LocalDate from = today.minusDays(6);
        Set<LocalDate> offs = holidays.findByTenantIdAndHolidayDateBetweenOrderByHolidayDate(tenantId, from, today)
                .stream().map(CompanyHoliday::getHolidayDate).collect(toSet());
        List<AttendanceRecord> recs = records.findByTenantIdAndWorkDateBetween(tenantId, from, today);
        List<LeaveRecord> fulls = leaves.findByTenantIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(tenantId, today, from)
                .stream().filter(l -> l.getLeaveType() != LeaveType.HALF_AM && l.getLeaveType() != LeaveType.HALF_PM).toList();
        long working = emps.stream().filter(e -> !Boolean.TRUE.equals(e.onLeave())).count();

        List<DashboardToday.Day> out = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            LocalDate day = d;
            boolean off = day.getDayOfWeek().getValue() >= 6 || offs.contains(day);
            int present = (int) recs.stream().filter(r -> r.getWorkDate().equals(day) && r.getClockInAt() != null).count();
            long onLeave = fulls.stream().filter(l -> !l.getStartDate().isAfter(day) && !l.getEndDate().isBefore(day))
                    .map(LeaveRecord::getEmpId).distinct().count();
            out.add(new DashboardToday.Day(day, present, off ? 0 : (int) Math.max(0, working - onLeave), off));
        }
        return out;
    }
}

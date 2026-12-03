package com.goodlifecoder.groupware.attendancerecord;

import com.goodlifecoder.groupware.common.client.HrClient;
import com.goodlifecoder.groupware.holiday.CompanyHoliday;
import com.goodlifecoder.groupware.holiday.HolidayRepository;
import com.goodlifecoder.groupware.leave.LeaveRecord;
import com.goodlifecoder.groupware.leave.LeaveRepository;
import com.goodlifecoder.groupware.workassignment.AssignmentRepository;
import com.goodlifecoder.groupware.worktype.WorkType;
import com.goodlifecoder.groupware.worktype.WorkTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
public class RecordService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul"); // work_date 는 한국 날짜

    private final RecordRepository records;
    private final AssignmentRepository assignments;
    private final HrClient hrClient;
    private final Clock clock;
    private final WorkTypeRepository workTypes;
    private final HolidayRepository hr;
    private final LeaveRepository leaves;


    public AttendanceRecord clockIn(UUID tenantId) {
        Long empId = empId();
        OffsetDateTime now = OffsetDateTime.now(clock);
        LocalDate today = now.atZoneSameInstant(KST).toLocalDate();
        if (records.existsByTenantIdAndEmpIdAndWorkDate(tenantId, empId, today))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 출근했습니다");
        Long workTypeId = assignments.findWorkTypeIds(tenantId, empId, today).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "근무 배정이 없습니다"));
        WorkType wt = workTypes.findById(workTypeId).orElseThrow();

        OffsetDateTime scheduledInAt = today.atTime(wt.getStartTime()).atZone(KST).toOffsetDateTime();
        OffsetDateTime scheduledOutAt = today.atTime(wt.getEndTime()).atZone(KST).toOffsetDateTime();
        int grace = wt.getLateGraceMinutes();
        boolean late = now.isAfter(scheduledInAt.plusMinutes(grace));
        int lateMinutes = late ? (int ) Duration.between(scheduledInAt,now ).toMinutes() : 0;

        Status status =late ? Status.LATE : Status.NORMAL;
        return records.save(new AttendanceRecord(tenantId, empId, today, ClockInSource.WEB,
                null, null, null, null, null, workTypeId, scheduledInAt, scheduledOutAt, grace, status, lateMinutes, now));
    }



    @Transactional
    public AttendanceRecord clockOut(UUID tenantId) {
        Long empId = empId();
        OffsetDateTime now = OffsetDateTime.now(clock);
        AttendanceRecord r = records.findByTenantIdAndEmpIdAndWorkDate(tenantId, empId, now.atZoneSameInstant(KST).toLocalDate())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "오늘 출근 기록이 없습니다"));
        if (r.getClockOutAt() != null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 퇴근했습니다");
        Status status = now.isBefore(r.getScheduledOutAt())
                ? (r.getStatus() == Status.LATE ?  Status.LATE_AND_EARLY : Status.EARLY_LEAVE) : r.getStatus();

        WorkType wt = workTypes.findById(r.getWorkTypeId()).orElseThrow();  //점심시간 알려고
        boolean holiday = hr.existsByTenantIdAndHolidayDate(tenantId, r.getWorkDate());

        int[] m = minutes(r,now,wt,holiday);                                   //NOW = 퇴근 시간
        r.clockOut(now, ClockOutSource.WEB, status, m[0], m[1], m[2], m[3]); // regular, overtime, rest_day, holiday
        return r;
    }

    private Long empId() {
        try {
            return hrClient.me().id();
        } catch (HttpClientErrorException.NotFound e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "직원 정보가 없습니다");
        }
    }
    private static OffsetDateTime max(OffsetDateTime a, OffsetDateTime b) { return a.isAfter(b) ? a : b; }
    private static OffsetDateTime min(OffsetDateTime a, OffsetDateTime b) { return a.isBefore(b) ? a : b; }

    private int[] minutes(AttendanceRecord r, OffsetDateTime out, WorkType wt, boolean holiday) {
        LocalDate d = r.getWorkDate();

        OffsetDateTime bs = d.atTime(wt.getBreakStartTime()).atZone(KST).toOffsetDateTime();
        OffsetDateTime be = d.atTime(wt.getBreakEndTime()).atZone(KST).toOffsetDateTime();

        long total = Duration.between(r.getClockInAt(), out).toMinutes();
        long brk = Math.max(0, Duration.between(max(r.getClockInAt(), bs), min(out, be)).toMinutes());
        int worked = (int) (total - brk);

        DayOfWeek dow = d.getDayOfWeek();
        if (holiday || dow == DayOfWeek.SUNDAY) return new int[]{0, 0, 0, worked};        // holiday
        if (dow == DayOfWeek.SATURDAY)          return new int[]{0, 0, worked, 0};        // rest_day
        return new int[]{Math.min(worked, 480), Math.max(0, worked - 480), 0, 0};          // regular, overtime
    }

    public List<DayResponse> findByMonth(UUID tenantId, YearMonth month){
        Long empId = empId();
        LocalDate from = month.atDay(1);
        LocalDate to = month.atEndOfMonth();

        //날짜 -> 기록
        Map<LocalDate, AttendanceRecord> recMap = new HashMap<>();
        for (AttendanceRecord r: records.findByTenantIdAndEmpIdAndWorkDateBetween(tenantId, empId,from,to)) {
            recMap.put(r.getWorkDate(),r);
        }

        //날짜 -> 휴일
        Map<LocalDate, CompanyHoliday>holMap = new HashMap<>();
        for (CompanyHoliday h : hr.findByTenantIdAndHolidayDateBetweenOrderByHolidayDate(tenantId,from, to)){
            holMap.put(h.getHolidayDate(),h);
        }

        //날짜 -> 휴가 유형 (기간을 하루씩 펼침)
        Map<LocalDate, String> leaveMap = new HashMap<>();
        for (LeaveRecord l : leaves.findByTenantIdAndEmpIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(tenantId, empId, to, from)) {
            l.getStartDate().datesUntil(l.getEndDate().plusDays(1)).forEach(d -> leaveMap.put(d, l.getLeaveType().getLabel()));
        }

        // 1일 ~ 말일 하루씩

        List<DayResponse> days = new ArrayList<>();
        for(LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)){
            days.add(DayResponse.of(d, recMap.get(d), holMap.get(d), leaveMap.get(d)));

        }
        return days;

    }
}

package com.goodlifecoder.groupware.attendancerecord;

import com.goodlifecoder.groupware.common.client.HrClient;
import com.goodlifecoder.groupware.holiday.HolidayRepository;
import com.goodlifecoder.groupware.workassignment.AssignmentRepository;
import com.goodlifecoder.groupware.worktype.WorkType;
import com.goodlifecoder.groupware.worktype.WorkTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
public class RecordService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul"); // work_date 는 한국 날짜
    private static final String DEFAULT_WORK_TYPE = "기본 근무";   // 배정이 없을 때 쓰는 회사 기본 근무유형

    private final RecordRepository records;
    private final AssignmentRepository assignments;
    private final HrClient hrClient;
    private final Clock clock;
    private final WorkTypeRepository workTypes;
    private final HolidayRepository hr;


    public AttendanceRecord clockIn(UUID tenantId) {
        Long empId = hrClient.myEmpId();
        OffsetDateTime now = OffsetDateTime.now(clock);
        LocalDate today = now.atZoneSameInstant(KST).toLocalDate();
        if (records.existsByTenantIdAndEmpIdAndWorkDate(tenantId, empId, today))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 출근했습니다");
        WorkType wt = assignments.findWorkTypeIds(tenantId, empId, today).stream().findFirst()
                .map(id -> workTypes.findById(id).orElseThrow())
                .orElseGet(() -> defaultWorkType(tenantId));   // 배정이 없으면 회사 기본 근무
        Long workTypeId = wt.getId();

        OffsetDateTime scheduledInAt = today.atTime(wt.getStartTime()).atZone(KST).toOffsetDateTime();
        OffsetDateTime scheduledOutAt = today.atTime(wt.getEndTime()).atZone(KST).toOffsetDateTime();
        int grace = wt.getLateGraceMinutes();
        boolean late = !offDay(tenantId, today) && now.isAfter(scheduledInAt.plusMinutes(grace)); // 휴무·휴일 출근은 지각 판정 안 함
        int lateMinutes = late ? (int ) Duration.between(scheduledInAt,now ).toMinutes() : 0;

        Status status =late ? Status.LATE : Status.NORMAL;
        return records.save(new AttendanceRecord(tenantId, empId, today, ClockInSource.WEB,
                null, null, null, null, null, workTypeId, scheduledInAt, scheduledOutAt, grace, status, lateMinutes, now));
    }



    /** 회사 기본 근무유형. 없으면 만든다: 09~18시, 점심 12~13시, 지각 허용 10분 */
    private WorkType defaultWorkType(UUID tenantId) {
        return workTypes.findByTenantIdAndName(tenantId, DEFAULT_WORK_TYPE).orElseGet(() -> workTypes.save(WorkType.builder()
                .tenantId(tenantId).name(DEFAULT_WORK_TYPE).startTime(LocalTime.of(9, 0)).endTime(LocalTime.of(18, 0))
                .breakStartTime(LocalTime.of(12, 0)).breakEndTime(LocalTime.of(13, 0)).lateGraceMinutes(10).build()));
    }

    @Transactional
    public AttendanceRecord clockOut(UUID tenantId) {
        Long empId = hrClient.myEmpId();
        OffsetDateTime now = OffsetDateTime.now(clock);
        AttendanceRecord r = records.findByTenantIdAndEmpIdAndWorkDate(tenantId, empId, now.atZoneSameInstant(KST).toLocalDate())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "오늘 출근 기록이 없습니다"));
        if (r.getClockOutAt() != null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 퇴근했습니다");
        Status status = !offDay(tenantId, r.getWorkDate()) && now.isBefore(r.getScheduledOutAt())
                ? (r.getStatus() == Status.LATE ?  Status.LATE_AND_EARLY : Status.EARLY_LEAVE) : r.getStatus();

        WorkType wt = workTypes.findById(r.getWorkTypeId()).orElseThrow();  //점심시간 알려고
        boolean holiday = hr.existsByTenantIdAndHolidayDate(tenantId, r.getWorkDate());

        int[] m = minutes(r,now,wt,holiday);                                   //NOW = 퇴근 시간
        r.clockOut(now, ClockOutSource.WEB, status, m[0], m[1], m[2], m[3]); // regular, overtime, rest_day, holiday
        return r;
    }

    @Transactional
    public AttendanceRecord correct(UUID tenantId, Long id, CorrectRequest req, UUID by) {
        AttendanceRecord r = records.findById(id).filter(x -> x.getTenantId().equals(tenantId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "기록이 없습니다"));
        OffsetDateTime in = req.clockInAt(), out = req.clockOutAt();
        if (!out.isAfter(in)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "퇴근이 출근보다 늦어야 합니다");

        boolean off = offDay(tenantId, r.getWorkDate());
        boolean late = !off && in.isAfter(r.getScheduledInAt().plusMinutes(r.getLateGraceMinutes()));
        boolean early = !off && out.isBefore(r.getScheduledOutAt());
        Status status = late ? (early ? Status.LATE_AND_EARLY : Status.LATE) : (early ? Status.EARLY_LEAVE : Status.NORMAL);
        r.correctIn(in, late ? (int) Duration.between(r.getScheduledInAt(), in).toMinutes() : 0, by, req.reason());

        WorkType wt = workTypes.findById(r.getWorkTypeId()).orElseThrow();
        int[] m = minutes(r, out, wt, hr.existsByTenantIdAndHolidayDate(tenantId, r.getWorkDate()));
        r.clockOut(out, ClockOutSource.ADMIN, status, m[0], m[1], m[2], m[3]);
        return r;
    }

    /* 토·일·회사 휴일. 이날 출근은 지각·조퇴 없이 시간만 휴무일·휴일 칸에 쌓인다 (급여에선 연장으로 합산) */
    private boolean offDay(UUID tenantId, LocalDate d) {
        return d.getDayOfWeek().getValue() >= 6 || hr.existsByTenantIdAndHolidayDate(tenantId, d);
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
}

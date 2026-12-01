package com.goodlifecoder.groupware.attendancerecord;

import com.goodlifecoder.groupware.common.client.UserClient;
import com.goodlifecoder.groupware.workassignment.assignmentRepository;
import com.goodlifecoder.groupware.worktype.WorkType;
import com.goodlifecoder.groupware.worktype.workTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class recordService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul"); // work_date 는 한국 날짜

    private final recordRepository records;
    private final assignmentRepository assignments;
    private final UserClient userClient;
    private final Clock clock;
    private final workTypeRepository workTypes;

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
        Status status = now.isAfter(scheduledInAt.plusMinutes(wt.getLateGraceMinutes())) ? Status.LATE : Status.NORMAL;
        return records.save(new AttendanceRecord(tenantId, empId, today, ClockInSource.WEB,
                null, null, null, null, null, workTypeId, null, null, null, Status.NORMAL, null, now));
    }

    @Transactional
    public AttendanceRecord clockOut(UUID tenantId) {
        Long empId = empId();
        OffsetDateTime now = OffsetDateTime.now(clock);
        AttendanceRecord r = records.findByTenantIdAndEmpIdAndWorkDate(tenantId, empId, now.atZoneSameInstant(KST).toLocalDate())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "오늘 출근 기록이 없습니다"));
        if (r.getClockOutAt() != null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 퇴근했습니다");

        r.clockOut(now, ClockOutSource.WEB, r.getStatus(), 0, 0, 0, 0); // TODO 계산 함수로 분 5칸 채우기
        return r;
    }

    private Long empId() {
        try {
            return userClient.me().employeeId();
        } catch (HttpClientErrorException.NotFound e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "직원 정보가 없습니다");
        }
    }
}

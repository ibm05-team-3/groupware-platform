package com.goodlifecoder.groupware.attendancerecord;


import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Entity
@Table(name = "attendance_record")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AttendanceRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private  Long id;

    @Column(nullable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private  Long empId;



    @Column(nullable = false)
    private LocalDate workDate;

    @Column
    private OffsetDateTime clockInAt;

    @Column
    private OffsetDateTime clockOutAt;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private ClockInSource clockInSource;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private ClockOutSource clockOutSource;

    @Column
    private  Integer workedMinutes;         // 휴게 제외 실근무 = 아래 4개의 합

    @Column
    private  Integer regularMinutes;        // 평일 8시간 이내 근무시간

    @Column
    private  Integer overtimeMinutes;       // 평일 8시간 초과 근무시간

    @Column
    private  Integer restDayMinutes;        // 토요일(휴무일) 근무

    @Column
    private  Integer holidayMinutes;        //주휴일(일요일)·공휴일 근무

    @Column
    private UUID correctedBy;

    @Column(length = 500)
    private  String correctionReason;

    @Column(nullable = false)
    @CreationTimestamp
    private  OffsetDateTime createdAt;

    @Column(nullable = false)
    @UpdateTimestamp
    private  OffsetDateTime updatedAt;
    //스냅샷
    @Column(nullable = false)
    private Long workTypeId;

    @Column
    private OffsetDateTime scheduledInAt;

    @Column
    private  OffsetDateTime scheduledOutAt;

    @Column
    private  Integer lateGraceMinutes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private  Status status;

    @Column
    private  Integer lateMinutes;

    public AttendanceRecord(UUID tenantId, Long empId, LocalDate workDate,
                            ClockInSource clockInSource, Integer workedMinutes,
                            Integer regularMinutes, Integer overtimeMinutes, Integer restDayMinutes,
                            Integer holidayMinutes, Long workTypeId, OffsetDateTime scheduledInAt,
                            OffsetDateTime scheduledOutAt, Integer lateGraceMinutes, Status status,
                            Integer lateMinutes, OffsetDateTime clockInAt) {
        this.tenantId = tenantId;
        this.empId = empId;
        this.workDate = workDate;
        this.clockInSource = clockInSource;
        this.workedMinutes = workedMinutes;
        this.regularMinutes = regularMinutes;
        this.overtimeMinutes = overtimeMinutes;
        this.restDayMinutes = restDayMinutes;
        this.holidayMinutes = holidayMinutes;
        this.workTypeId = workTypeId;
        this.scheduledInAt = scheduledInAt;
        this.scheduledOutAt = scheduledOutAt;
        this.lateGraceMinutes = lateGraceMinutes;
        this.status = status;
        this.lateMinutes = lateMinutes;
        this.clockInAt = clockInAt;
    }
    /* 관리자 수정: 출근 쪽만 바꾸고 퇴근·근무분은 clockOut으로 다시 계산 */
    public void correctIn(OffsetDateTime in, int lateMinutes, UUID by, String reason) {
        this.clockInAt = in;
        this.clockInSource = ClockInSource.ADMIN;
        this.lateMinutes = lateMinutes;
        this.correctedBy = by;
        this.correctionReason = reason;
    }

    public void clockOut(OffsetDateTime at, ClockOutSource source, Status status,
                         int regular, int overtime, int restDay, int holiday) {
        this.clockOutAt = at;
        this.clockOutSource = source;
        this.status = status;
        this.regularMinutes = regular;
        this.overtimeMinutes = overtime;
        this.restDayMinutes = restDay;
        this.holidayMinutes = holiday;
        this.workedMinutes = regular + overtime + restDay + holiday; // ck_ar_worked_sum과 항상 맞게
    }
}

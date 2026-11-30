package com.goodlifecoder.groupware.attendancerecord;


import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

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



}

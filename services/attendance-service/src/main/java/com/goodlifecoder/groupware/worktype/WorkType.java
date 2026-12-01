package com.goodlifecoder.groupware.worktype;

import com.goodlifecoder.groupware.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;

import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalTime;
import java.util.UUID;

@Entity
@Getter
@Table(name = "work_type")
@NoArgsConstructor(access =  AccessLevel.PROTECTED)
public class WorkType extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;



    @Column(nullable = false, updatable = false)
    private UUID tenantId;              //회사 구분

    @Column(nullable = false, length = 100)
    private  String name;                //근무 유형 이름


    @Column(nullable = false)
    private LocalTime startTime;

    @Column(nullable = false)
    private LocalTime endTime;

    @Column(nullable = false)
    private LocalTime breakStartTime;

    @Column(nullable = false)
    private LocalTime breakEndTime;

    @Column(nullable = false)
    private Integer lateGraceMinutes;   // 지각 허용시간

    @Column(nullable = false)
    private Boolean active;             // 삭제시  false(신규직원들 false 데이터 적용 불가)

    @Builder
    public WorkType(UUID tenantId, String name,LocalTime breakStartTime, LocalTime breakEndTime, LocalTime startTime,
                    LocalTime endTime,
                    Integer lateGraceMinutes, Boolean active) {

        this.tenantId = tenantId;
        this.name = name;
        this.breakEndTime = breakEndTime;
        this.breakStartTime =breakStartTime;
        this.startTime = startTime;
        this.endTime = endTime;
        this.lateGraceMinutes = lateGraceMinutes != null? lateGraceMinutes : 0;
        this.active = active != null ? active : true;
    }
}

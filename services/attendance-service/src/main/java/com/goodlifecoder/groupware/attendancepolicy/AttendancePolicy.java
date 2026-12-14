package com.goodlifecoder.groupware.attendancepolicy;


import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Entity
@Table(name = "attendance_policy")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AttendancePolicy {

    @Id
    private UUID tenantId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WeekBasis weekBasis;

    @Column(nullable = false)
    private OffsetDateTime updatedAt;

    @Column(nullable = false)
    private UUID updatedBy;



    public AttendancePolicy(UUID tenantId,WeekBasis weekBasis, UUID userId) {
        this.tenantId = tenantId;
        change(weekBasis,userId);

    }
    public void change (WeekBasis weekBasis, UUID userId){
        this.weekBasis = weekBasis;
        this.updatedBy = userId;
        this.updatedAt = OffsetDateTime.now();
    }
}

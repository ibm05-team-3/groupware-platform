package com.goodlifecoder.groupware.workassignment;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import static com.goodlifecoder.groupware.workassignment.TargetType.COMPANY;
import static com.goodlifecoder.groupware.workassignment.TargetType.EMPLOYEE;

@Getter
@Entity
@Table(name = "work_assignment")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private  Long workTypeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)  // COMPANY, EMPLOYEE
    private TargetType targetType;

    @Column
    private Long targetId;

    @Column(nullable = false)
    private LocalDate startDate;

    @Column
    private  LocalDate endDate;

    @Column(length = 500)
    private String memo;

    @Column(nullable = false)
    private OffsetDateTime createdAt;

    @Column(nullable = false)
    private  UUID createdBy;

    @Column(nullable = false)
    private OffsetDateTime updatedAt;




    public WorkAssignment(UUID tenantId, Long workTypeId, Long targetId, LocalDate startDate,
                          LocalDate endDate, String memo,  UUID userId
                            ) {
        this.tenantId = tenantId;
        this.workTypeId = workTypeId;
        this.targetId = targetId ;
        this.targetType = (targetId != null) ? EMPLOYEE:COMPANY;
        this.startDate = startDate;
        this.endDate = endDate;
        this.memo = memo;
        this.createdAt = this.updatedAt = OffsetDateTime.now();
        this.createdBy = userId;


    }
    public void change(Long workTypeId, LocalDate endDate, String memo){

        this.workTypeId= workTypeId;
        this.endDate = endDate;
        this.memo = memo;
        this.updatedAt = OffsetDateTime.now();

    }

}

package com.goodlifecoder.groupware.leave;

import jakarta.persistence.*;
import lombok.Getter;

import java.time.LocalDate;
import java.util.UUID;

@Entity
@Getter
@Table(name = "leave_record")
public class LeaveRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id  ;

    @Column(nullable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private Long empId;

    @Column(nullable = false, length =  20)
    private String leaveType ;

    @Column(nullable = false)
    private LocalDate startDate;

    @Column(nullable = false)
    private  LocalDate endDate;

    @Column(nullable = false)
    private  Long approvalDocumentId;


}

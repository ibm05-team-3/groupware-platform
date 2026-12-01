package com.goodlifecoder.groupware.holiday;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Date;
import java.util.UUID;

@Getter
@Entity
@Table(name = "company_holiday")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CompanyHoliday {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private  UUID tenantId;

    @Column(nullable = false)
    private LocalDate holidayDate;

    @Column(nullable = false,length = 50)
    private  String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private  HolidayType holidayType;

    @Column(nullable = false)
    private OffsetDateTime createdAt;

    public CompanyHoliday(LocalDate holidayDate, UUID tenantId, String name, HolidayType holidayType ) {
        this.holidayDate = holidayDate;
        this.tenantId = tenantId;

        this.name = name;
        this.holidayType = holidayType;
        this.createdAt = OffsetDateTime.now();
    }
}

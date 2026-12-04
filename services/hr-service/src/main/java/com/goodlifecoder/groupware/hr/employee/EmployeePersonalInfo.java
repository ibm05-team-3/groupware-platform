package com.goodlifecoder.groupware.hr.employee;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.type.YesNoConverter;

import java.time.LocalDate;

/**
 * 직원 개인정보 묶음 (컬럼은 employees 테이블에 그대로 있다).
 *
 * 따로 묶은 이유: 퇴사 시 "개인정보는 비우고 사번·이름·입퇴사일·이력은 남긴다" 는 규칙을
 * 필드를 하나하나 지우는 대신 이 묶음을 통째로 비우는 것으로 표현하려고.
 * 새 개인정보 항목을 추가할 때 여기에 넣으면 퇴사 시 자동으로 함께 비워진다.
 */
@Getter
@Embeddable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmployeePersonalInfo {

    /** M / F */
    @Column(name = "gender", length = 1)
    private String gender;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    /** 양음구분 SOLAR(양력) / LUNAR(음력) */
    @Column(name = "calendar_type", length = 10)
    private String calendarType;

    /** 공통코드 EDUCATION_LEVEL */
    @Column(name = "education_level_code", length = 30)
    private String educationLevelCode;

    /** 학과 */
    @Column(name = "school_dept", length = 100)
    private String schoolDept;

    @Column(name = "major", length = 100)
    private String major;

    /** 휴대전화 */
    @Column(name = "mobile", length = 30)
    private String mobile;

    @Column(name = "emergency_phone", length = 30)
    private String emergencyPhone;

    @Column(name = "email", length = 100)
    private String email;

    @Column(name = "zip_code", length = 10)
    private String zipCode;

    @Column(name = "address", length = 255)
    private String address;

    @Column(name = "address_detail", length = 255)
    private String addressDetail;

    @Column(name = "address_en", length = 255)
    private String addressEn;

    @Convert(converter = YesNoConverter.class)
    @Column(name = "married_yn", length = 1)
    private Boolean marriedYn;

    /** 외국국적 (내국인은 비움) */
    @Column(name = "nationality", length = 50)
    private String nationality;

    public static EmployeePersonalInfo of(String gender, LocalDate birthDate, String calendarType,
                                          String educationLevelCode, String schoolDept, String major,
                                          String mobile, String emergencyPhone, String email,
                                          String zipCode, String address, String addressDetail, String addressEn,
                                          Boolean marriedYn, String nationality) {
        EmployeePersonalInfo info = new EmployeePersonalInfo();
        info.gender = gender;
        info.birthDate = birthDate;
        info.calendarType = calendarType;
        info.educationLevelCode = educationLevelCode;
        info.schoolDept = schoolDept;
        info.major = major;
        info.mobile = mobile;
        info.emergencyPhone = emergencyPhone;
        info.email = email;
        info.zipCode = zipCode;
        info.address = address;
        info.addressDetail = addressDetail;
        info.addressEn = addressEn;
        info.marriedYn = marriedYn;
        info.nationality = nationality;
        return info;
    }

    /** 모든 값이 비어 있는 상태 (퇴사 시 이것으로 교체) */
    public static EmployeePersonalInfo empty() {
        return new EmployeePersonalInfo();
    }
}

package com.goodlifecoder.groupware.hr.employee.record.dto;

import com.goodlifecoder.groupware.hr.employee.record.EmployeeCareer;
import com.goodlifecoder.groupware.hr.employee.record.EmployeeEducation;
import com.goodlifecoder.groupware.hr.employee.record.EmployeeFamily;
import com.goodlifecoder.groupware.hr.employee.record.EmployeeLanguage;
import com.goodlifecoder.groupware.hr.employee.record.EmployeeLicense;

import java.time.LocalDate;

/** 인사정보 하단 탭 그리드의 행 응답들 */
public final class EmployeeRecordResponses {

    private EmployeeRecordResponses() {
    }

    public record FamilyResponse(Long id, String relationCode, String name, LocalDate birthDate,
                                 boolean livingTogetherYn, boolean dependentYn, String remark) {
        public static FamilyResponse from(EmployeeFamily f) {
            return new FamilyResponse(f.getId(), f.getRelationCode(), f.getName(), f.getBirthDate(),
                    f.isLivingTogetherYn(), f.isDependentYn(), f.getRemark());
        }
    }

    public record EducationResponse(Long id, String schoolName, String degreeCode, String major,
                                    LocalDate admissionDate, LocalDate graduationDate, String graduationStatus,
                                    String remark) {
        public static EducationResponse from(EmployeeEducation e) {
            return new EducationResponse(e.getId(), e.getSchoolName(), e.getDegreeCode(), e.getMajor(),
                    e.getAdmissionDate(), e.getGraduationDate(), e.getGraduationStatus(), e.getRemark());
        }
    }

    public record CareerResponse(Long id, String companyName, String departmentName, String positionName,
                                 String duty, LocalDate startDate, LocalDate endDate, String remark) {
        public static CareerResponse from(EmployeeCareer c) {
            return new CareerResponse(c.getId(), c.getCompanyName(), c.getDepartmentName(), c.getPositionName(),
                    c.getDuty(), c.getStartDate(), c.getEndDate(), c.getRemark());
        }
    }

    public record LicenseResponse(Long id, String licenseName, String licenseGrade, String licenseNo,
                                  String issuer, LocalDate acquiredDate, String remark) {
        public static LicenseResponse from(EmployeeLicense l) {
            return new LicenseResponse(l.getId(), l.getLicenseName(), l.getLicenseGrade(), l.getLicenseNo(),
                    l.getIssuer(), l.getAcquiredDate(), l.getRemark());
        }
    }

    public record LanguageResponse(Long id, String languageCode, String testName, String score, String testGrade,
                                   LocalDate testDate, LocalDate expiryDate, String remark) {
        public static LanguageResponse from(EmployeeLanguage l) {
            return new LanguageResponse(l.getId(), l.getLanguageCode(), l.getTestName(), l.getScore(),
                    l.getTestGrade(), l.getTestDate(), l.getExpiryDate(), l.getRemark());
        }
    }
}

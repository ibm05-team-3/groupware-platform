package com.goodlifecoder.groupware.hr.employee.record.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 인사정보 하단 탭 그리드의 행 요청들. id 가 없으면 추가, 있으면 수정.
 * 다섯 탭 모두 단순한 입력 행이라 한 파일에 모아 둔다 (탭 하나 = record 하나).
 */
public final class EmployeeRecordRequests {

    private EmployeeRecordRequests() {
    }

    /** 모든 행 요청이 공통으로 가진 것: 기존 행이면 id */
    public interface Row {
        Long id();
    }

    public record FamilyRequest(
            Long id,
            @NotBlank @Size(max = 30) String relationCode,
            @NotBlank @Size(max = 50) String name,
            LocalDate birthDate,
            Boolean livingTogetherYn,
            Boolean dependentYn,
            @Size(max = 500) String remark
    ) implements Row {
    }

    public record EducationRequest(
            Long id,
            @NotBlank @Size(max = 100) String schoolName,
            @Size(max = 30) String degreeCode,
            @Size(max = 100) String major,
            LocalDate admissionDate,
            LocalDate graduationDate,
            @Size(max = 20) String graduationStatus,
            @Size(max = 500) String remark
    ) implements Row {
    }

    public record CareerRequest(
            Long id,
            @NotBlank @Size(max = 100) String companyName,
            @Size(max = 100) String departmentName,
            @Size(max = 50) String positionName,
            @Size(max = 200) String duty,
            LocalDate startDate,
            LocalDate endDate,
            @Size(max = 500) String remark
    ) implements Row {
    }

    public record LicenseRequest(
            Long id,
            @NotBlank @Size(max = 100) String licenseName,
            @Size(max = 50) String licenseGrade,
            @Size(max = 50) String licenseNo,
            @Size(max = 100) String issuer,
            LocalDate acquiredDate,
            @Size(max = 500) String remark
    ) implements Row {
    }

    public record LanguageRequest(
            Long id,
            @NotBlank @Size(max = 30) String languageCode,
            @NotBlank @Size(max = 50) String testName,
            @Size(max = 20) String score,
            @Size(max = 20) String testGrade,
            LocalDate testDate,
            LocalDate expiryDate,
            @Size(max = 500) String remark
    ) implements Row {
    }
}

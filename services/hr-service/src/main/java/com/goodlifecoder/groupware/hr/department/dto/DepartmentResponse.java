package com.goodlifecoder.groupware.hr.department.dto;

import com.goodlifecoder.groupware.hr.department.Department;

import java.time.OffsetDateTime;

/**
 * 부서 응답. 목록은 평평한 리스트로 주고 트리 모양은 화면에서 parentDepartmentId 로 만든다.
 * 근무지역 등은 코드 값만 준다 (이름은 화면이 공통코드 목록으로 표시 → 응답이 가볍고 코드명 변경이 바로 반영).
 */
public record DepartmentResponse(
        Long id,
        Long parentDepartmentId,
        String code,
        String name,
        String nameEn,
        String abbrName,
        String workLocationCode,
        String researchAdminCode,
        Long delegatedDepartmentId,
        Long headEmployeeId,
        int sortOrder,
        String remark,
        boolean useYn,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    public static DepartmentResponse from(Department department) {
        return new DepartmentResponse(
                department.getId(),
                department.getParentDepartmentId(),
                department.getCode(),
                department.getName(),
                department.getNameEn(),
                department.getAbbrName(),
                department.getWorkLocationCode(),
                department.getResearchAdminCode(),
                department.getDelegatedDepartmentId(),
                department.getHeadEmployeeId(),
                department.getSortOrder(),
                department.getRemark(),
                department.isUseYn(),
                department.getCreatedAt(),
                department.getUpdatedAt());
    }
}

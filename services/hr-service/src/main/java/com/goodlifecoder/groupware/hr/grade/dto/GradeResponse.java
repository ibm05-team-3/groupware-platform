package com.goodlifecoder.groupware.hr.grade.dto;

import com.goodlifecoder.groupware.hr.grade.Grade;

import java.time.OffsetDateTime;

public record GradeResponse(
        Long id,
        String code,
        String name,
        String nameEn,
        boolean promotionYn,
        int sortOrder,
        String remark,
        boolean useYn,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    public static GradeResponse from(Grade grade) {
        return new GradeResponse(
                grade.getId(),
                grade.getCode(),
                grade.getName(),
                grade.getNameEn(),
                grade.isPromotionYn(),
                grade.getSortOrder(),
                grade.getRemark(),
                grade.isUseYn(),
                grade.getCreatedAt(),
                grade.getUpdatedAt());
    }
}

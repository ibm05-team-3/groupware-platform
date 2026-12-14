package com.goodlifecoder.groupware.hr.job.dto;

import com.goodlifecoder.groupware.hr.job.Job;

import java.time.OffsetDateTime;

public record JobResponse(
        Long id,
        String code,
        String name,
        String nameEn,
        int sortOrder,
        String remark,
        boolean useYn,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    public static JobResponse from(Job job) {
        return new JobResponse(
                job.getId(),
                job.getCode(),
                job.getName(),
                job.getNameEn(),
                job.getSortOrder(),
                job.getRemark(),
                job.isUseYn(),
                job.getCreatedAt(),
                job.getUpdatedAt());
    }
}

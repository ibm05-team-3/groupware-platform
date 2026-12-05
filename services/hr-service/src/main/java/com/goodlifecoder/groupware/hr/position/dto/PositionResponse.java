package com.goodlifecoder.groupware.hr.position.dto;

import com.goodlifecoder.groupware.hr.position.Position;

import java.time.OffsetDateTime;

public record PositionResponse(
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
    public static PositionResponse from(Position position) {
        return new PositionResponse(
                position.getId(),
                position.getCode(),
                position.getName(),
                position.getNameEn(),
                position.getSortOrder(),
                position.getRemark(),
                position.isUseYn(),
                position.getCreatedAt(),
                position.getUpdatedAt());
    }
}

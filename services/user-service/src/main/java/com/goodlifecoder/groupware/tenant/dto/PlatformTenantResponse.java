package com.goodlifecoder.groupware.tenant.dto;

import java.time.OffsetDateTime;

/**
 * 본사 테넌트 목록의 한 줄. status 는 ACTIVE 또는 SUSPENDED 다.
 *
 * @author 조휘재
 * 작성일: 2026-12-08
 */
public record PlatformTenantResponse(
        String name,
        String slug,
        String status,
        OffsetDateTime createdAt
) {
}

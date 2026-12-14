package com.goodlifecoder.groupware.tenant.dto;

import java.time.OffsetDateTime;

/**
 * 회원이 고를 수 있는 테넌트. 주소에는 slug 를 쓴다.
 * createdAt 은 테넌트를 만든 시각이다. 없는 응답은 null 이다.
 */
public record TenantResponse(String name, String slug, OffsetDateTime createdAt) {

    public TenantResponse(String name, String slug) {
        this(name, slug, null);
    }
}

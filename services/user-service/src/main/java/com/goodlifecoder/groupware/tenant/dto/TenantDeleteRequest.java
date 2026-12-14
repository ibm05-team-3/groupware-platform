package com.goodlifecoder.groupware.tenant.dto;

/**
 * 테넌트 삭제 확인. slug 는 지금 테넌트의 주소 이름과 같아야 한다.
 */
public record TenantDeleteRequest(String slug) {
}

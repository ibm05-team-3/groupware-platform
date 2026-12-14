package com.goodlifecoder.groupware.tenant.dto;

/**
 * 본사가 테넌트에 넣는 가입자. 로그인 이메일이다.
 *
 * @author 조휘재
 * 작성일: 2026-12-08
 */
public record PlatformTenantMemberRequest(String email) {
}

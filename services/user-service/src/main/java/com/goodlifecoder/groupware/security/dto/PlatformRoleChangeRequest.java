package com.goodlifecoder.groupware.security.dto;

/**
 * 직원에게 붙은 본사 역할을 다른 코드로 바꿀 때 받는 본문.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
public record PlatformRoleChangeRequest(String roleCode) {
}

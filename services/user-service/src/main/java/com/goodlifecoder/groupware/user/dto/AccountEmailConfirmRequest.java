package com.goodlifecoder.groupware.user.dto;

/**
 * 새 이메일과 그 주소로 받은 확인 코드.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
public record AccountEmailConfirmRequest(String email, String code) {
}

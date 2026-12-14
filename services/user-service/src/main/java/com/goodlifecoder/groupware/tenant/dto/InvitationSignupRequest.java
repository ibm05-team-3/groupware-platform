package com.goodlifecoder.groupware.tenant.dto;

/**
 * 초대 링크 가입 본문. 이메일은 초대 행에 있다.
 *
 * @author 조휘재
 * 작성일: 2026-12-01
 */
public record InvitationSignupRequest(String token, String password) {
}

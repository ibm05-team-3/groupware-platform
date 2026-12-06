package com.goodlifecoder.groupware.tenant.dto;

/**
 * 초대 링크에 보여줄 이메일과, 그 이메일의 활성 계정이 있는지.
 *
 * @author 조휘재
 * 작성일: 2026-12-01
 */
public record InvitationEmailResponse(String email, boolean registered) {
}

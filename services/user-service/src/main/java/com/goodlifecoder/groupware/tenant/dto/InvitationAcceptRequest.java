package com.goodlifecoder.groupware.tenant.dto;

/**
 * 초대 수락 본문. token 은 메일의 수락 링크에 있던 원문이다.
 */
public record InvitationAcceptRequest(String token) {
}

package com.goodlifecoder.groupware.user.dto;

/**
 * 로그인 회원의 계정. email 이 없으면 null 이다.
 * hasPassword 는 비밀번호가 있을 때, google 과 naver 는 그 소셜이 연결됐을 때 true 다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
public record AccountProfileResponse(String email, boolean hasPassword, boolean google, boolean naver) {
}

package com.goodlifecoder.groupware.security.dto;

import java.util.List;

/**
 * 현재 세션 토큰의 권한. 메뉴를 가릴 때 쓴다. 이 응답으로 API 권한 검사를 대신하지 않는다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
public record SessionPermissionsResponse(List<String> permissions) {
}

package com.goodlifecoder.groupware.messenger.service;

import java.util.UUID;

/**
 * 토큰 하나가 가리키는 메신저 사용자. 멤버 식별은 employeeId 로 한다. (결재선·피커와 같은 기준)
 * tenantId, userId 는 서명 검증된 JWT 에서, 나머지는 hr-service 에서 온다.
 */
public record MessengerIdentity(UUID tenantId, UUID userId, Long employeeId, String name, String departmentName) {
}

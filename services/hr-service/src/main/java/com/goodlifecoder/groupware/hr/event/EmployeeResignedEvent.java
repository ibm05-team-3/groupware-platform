package com.goodlifecoder.groupware.hr.event;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 퇴사 확정 (애플리케이션 내부 이벤트). 계정이 연결된 직원만 만든다.
 * 커밋된 뒤 EmployeeResignedPublisher 가 Kafka 로 보낸다. userId 는 퇴사로 비우기 전 값.
 */
public record EmployeeResignedEvent(UUID tenantId, UUID userId, Long employeeId, LocalDate resignDate, Instant occurredAt) {
}

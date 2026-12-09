package com.goodlifecoder.groupware.hr.event;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 퇴사 — 멤버십 해제 요청 (Kafka 토픽 hr.employee.resigned, 키 tenant_id, 값 proto EmployeeResigned).
 * user-service 가 받아 그 회사에서 그 계정의 멤버십을 끊는다. 명세: Confluence 「hr-service API 요청 명세서 (서버 요청)」.
 *
 * 바로 보내지 않고 퇴직 확정과 같은 트랜잭션에 outbox 로 저장한다 → 확정이 롤백되면 요청도 없고,
 * 커밋됐으면 서버가 죽거나 Kafka 가 잠시 실패해도 OutboxRelay 가 보낼 때까지 다시 시도한다.
 * eventId 는 여기서 한 번 정해 재시도해도 같다 → user-service 가 같은 요청을 두 번 받아도 구분할 수 있다.
 */
@Component
@RequiredArgsConstructor
public class EmployeeResignedPublisher {

    public static final String TOPIC = "hr.employee.resigned";

    private final OutboxMessageRepository outboxRepository;

    @Transactional(propagation = Propagation.MANDATORY) // 퇴직 확정 트랜잭션 안에서만
    public void enqueue(UUID tenantId, UUID userId, Long employeeId, LocalDate resignDate) {
        EmployeeResigned message = EmployeeResigned.newBuilder()
                .setEventId(UUID.randomUUID().toString())
                .setTenantId(tenantId.toString())
                .setUserId(userId.toString())
                .setEmployeeId(employeeId)
                .setResignDate(resignDate.toString())
                .setOccurredAt(Instant.now().toString())
                .build();
        outboxRepository.save(OutboxMessage.create(tenantId, TOPIC, tenantId.toString(), message.toByteArray()));
    }
}

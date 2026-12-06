package com.goodlifecoder.groupware.hr.event;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.StringUtils;

import java.util.UUID;

/**
 * 퇴사 — 멤버십 해제 요청 (Kafka 토픽 hr.employee.resigned, 키 tenant_id, 값 proto EmployeeResigned).
 * user-service 가 받아 그 회사에서 그 계정의 멤버십을 끊는다. 명세: Confluence 「hr-service API 요청 명세서 (서버 요청)」.
 *
 * 퇴직 발령 확정이 커밋된 뒤에 보낸다: 확정이 롤백됐는데 멤버십만 끊기면 안 되므로.
 * spring.kafka.bootstrap-servers 가 없으면(로컬·테스트) 보내지 않고 경고만 남긴다 (브로커 없이 보내면 요청이 1분 멈춤).
 * shortcut: 보내기 전에 서버가 죽거나 Kafka 가 실패하면 메시지가 사라진다(오류 로그만 남음) → 퇴사자가 그 회사에 계속 로그인할 수 있다.
 *           운영 전에 outbox(같은 트랜잭션에 테이블로 저장하고 따로 재시도)로 바꾼다
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmployeeResignedPublisher {

    public static final String TOPIC = "hr.employee.resigned";

    private final KafkaTemplate<String, byte[]> kafkaTemplate;

    @Value("${spring.kafka.bootstrap-servers:}")
    private String bootstrapServers;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void publish(EmployeeResignedEvent event) {
        String eventId = UUID.randomUUID().toString();
        if (!StringUtils.hasText(bootstrapServers)) {
            log.warn("Kafka 설정 없음: 퇴사 멤버십 해제 요청을 보내지 않음 tenant={}, employeeId={}", event.tenantId(), event.employeeId());
            return;
        }
        EmployeeResigned message = EmployeeResigned.newBuilder()
                .setEventId(eventId)
                .setTenantId(event.tenantId().toString())
                .setUserId(event.userId().toString())
                .setEmployeeId(event.employeeId())
                .setResignDate(event.resignDate().toString())
                .setOccurredAt(event.occurredAt().toString())
                .build();
        // 확정은 이미 커밋됐다: 여기서 예외가 나가면 확정 API 가 실패(500)로 보이므로 잡아서 로그만 남긴다
        try {
            kafkaTemplate.send(TOPIC, event.tenantId().toString(), message.toByteArray())
                    .whenComplete((result, e) -> {
                        if (e != null) {
                            logFailure(eventId, event, e);
                        }
                    });
        } catch (RuntimeException e) {
            logFailure(eventId, event, e);
        }
    }

    // 개인정보는 남기지 않는다. user-service 쪽에서 수동 처리할 수 있게 id 만
    private static void logFailure(String eventId, EmployeeResignedEvent event, Throwable e) {
        log.error("퇴사 멤버십 해제 요청 발행 실패: eventId={}, tenant={}, employeeId={}, userId={}",
                eventId, event.tenantId(), event.employeeId(), event.userId(), e);
    }
}

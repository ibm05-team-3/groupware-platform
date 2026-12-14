package com.goodlifecoder.groupware.hr.event;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * outbox 에 쌓인 메시지를 Kafka 로 보낸다 (기본 5초마다). 보내지면 지우고, 실패하면 남겨 두고 다음 번에 다시.
 * 회사 하나에서 실패하면 그 회사는 다음 번으로 미룬다 (같은 회사 메시지 순서 유지), 다른 회사는 계속 보낸다.
 *
 * spring.kafka.bootstrap-servers 가 없으면(로컬·테스트) 보내지 않는다 → 메시지는 outbox 에 남아 있다가 설정되면 보내진다.
 * shortcut: 서버를 여러 대 띄우면 같은 메시지를 두 번 보낼 수 있다 (user-service 가 eventId 로 구분), 여러 대 운영이 정해지면 ShedLock 같은 실행 잠금 추가
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelay {

    private final OutboxMessageRepository outboxRepository;
    private final KafkaTemplate<String, byte[]> kafkaTemplate;

    @Value("${spring.kafka.bootstrap-servers:}")
    private String bootstrapServers;

    @Scheduled(initialDelayString = "${hr.outbox.relay-delay:5000}", fixedDelayString = "${hr.outbox.relay-delay:5000}")
    public void relay() {
        if (!StringUtils.hasText(bootstrapServers)) {
            return;
        }
        for (UUID tenantId : outboxRepository.findTenantIds()) {
            for (OutboxMessage message : outboxRepository.findTop100ByTenantIdOrderByIdAsc(tenantId)) {
                if (!send(message)) {
                    break;
                }
            }
        }
    }

    private boolean send(OutboxMessage message) {
        try {
            kafkaTemplate.send(message.getTopic(), message.getMessageKey(), message.getPayload()).get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) { // 실패·시간 초과 → 남겨 두고 다음 번에
            outboxRepository.increaseAttempts(message.getTenantId(), message.getId());
            // 개인정보는 남기지 않는다. 오래 남으면 outbox_messages 의 id 로 찾아 수동 처리
            log.error("Kafka 메시지 보내기 실패(다음에 다시 시도): outboxId={}, tenant={}, topic={}, 실패 {}회",
                    message.getId(), message.getTenantId(), message.getTopic(), message.getAttempts() + 1, e);
            return false;
        }
        outboxRepository.deleteSent(message.getTenantId(), message.getId());
        return true;
    }
}

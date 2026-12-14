package com.goodlifecoder.groupware.hr.event;

import com.goodlifecoder.groupware.hr.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * 보낼 Kafka 메시지 (outbox). 업무 데이터와 같은 트랜잭션에 저장 → 커밋되면 반드시 남고, 롤백되면 같이 사라진다.
 * OutboxRelay 가 따로 읽어 보내고, 보내지면 지운다. 실패하면 남겨 두고 다음 번에 다시 보낸다.
 */
@Getter
@Entity
@Table(name = "outbox_messages", indexes = @Index(name = "idx_outbox_messages_tenant", columnList = "tenant_id, id"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxMessage extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "topic", nullable = false, length = 100, updatable = false)
    private String topic;

    /** Kafka 키 (같은 키는 같은 파티션 → 순서 유지) */
    @Column(name = "message_key", nullable = false, length = 100, updatable = false)
    private String messageKey;

    /** 보낼 값 그대로 (proto 바이트). PostgreSQL 은 BYTEA */
    @Column(name = "payload", nullable = false, length = 10000, updatable = false)
    private byte[] payload;

    /** 보내기 실패 횟수 (운영에서 오래 남은 메시지를 찾기 위해) */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    public static OutboxMessage create(UUID tenantId, String topic, String messageKey, byte[] payload) {
        OutboxMessage message = new OutboxMessage();
        message.tenantId = tenantId;
        message.topic = topic;
        message.messageKey = messageKey;
        message.payload = payload;
        return message;
    }
}

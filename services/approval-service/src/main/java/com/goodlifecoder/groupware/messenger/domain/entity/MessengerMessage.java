package com.goodlifecoder.groupware.messenger.domain.entity;

import com.goodlifecoder.groupware.messenger.domain.enums.MessageType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** 메시지 (테이블: messenger_messages). 저장 후 수정·삭제하지 않는다. */
@Getter
@Entity
@Table(name = "messenger_messages")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MessengerMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "room_id", nullable = false, updatable = false)
    private Long roomId;

    /** SYSTEM 메시지는 NULL */
    @Column(name = "sender_employee_id", updatable = false)
    private Long senderEmployeeId;

    /** 발신 시점 이름 스냅샷 */
    @Column(name = "sender_name", nullable = false, updatable = false, length = 50)
    private String senderName;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false, length = 10)
    private MessageType type;

    @Column(name = "content", nullable = false, updatable = false, columnDefinition = "text")
    private String content;

    @Column(name = "client_msg_id", updatable = false)
    private UUID clientMsgId;

    /** 알림(SYSTEM) 메시지를 눌렀을 때 이동할 화면 경로 (예: /approvals/documents/12). 서버가 만든 값만 들어간다. TEXT 는 NULL */
    @Column(name = "link_path", updatable = false, length = 200)
    private String linkPath;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private MessengerMessage(UUID tenantId, Long roomId, Long senderEmployeeId, String senderName,
                             MessageType type, String content, UUID clientMsgId, String linkPath) {
        this.tenantId = tenantId;
        this.roomId = roomId;
        this.senderEmployeeId = senderEmployeeId;
        this.senderName = senderName;
        this.type = type;
        this.content = content;
        this.clientMsgId = clientMsgId;
        this.linkPath = linkPath;
        this.createdAt = Instant.now();
    }

    public static MessengerMessage text(UUID tenantId, Long roomId, Long senderEmployeeId,
                                        String senderName, String content, UUID clientMsgId) {
        return new MessengerMessage(tenantId, roomId, senderEmployeeId, senderName,
                MessageType.TEXT, content, clientMsgId, null);
    }

    /** 발신자가 없는 알림 메시지. senderName 은 "결재" 같은 알림 출처 이름이다. */
    public static MessengerMessage system(UUID tenantId, Long roomId, String senderName,
                                          String content, String linkPath) {
        return new MessengerMessage(tenantId, roomId, null, senderName,
                MessageType.SYSTEM, content, null, linkPath);
    }
}

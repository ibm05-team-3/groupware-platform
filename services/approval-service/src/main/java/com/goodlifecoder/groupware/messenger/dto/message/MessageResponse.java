package com.goodlifecoder.groupware.messenger.dto.message;

import com.goodlifecoder.groupware.messenger.domain.entity.MessengerMessage;
import com.goodlifecoder.groupware.messenger.domain.enums.MessageType;

import java.time.Instant;

/**
 * 메시지 응답. WebSocket 으로 푸시하는 message.new 이벤트의 data 와 같은 모양이다.
 * linkPath 는 알림(SYSTEM) 메시지에서 이동할 화면 경로이고, 일반 메시지는 null 이다.
 */
public record MessageResponse(
        Long id,
        Long roomId,
        Long senderEmployeeId,
        String senderName,
        MessageType type,
        String content,
        Instant createdAt,
        String linkPath
) {
    public static MessageResponse from(MessengerMessage m) {
        return new MessageResponse(m.getId(), m.getRoomId(), m.getSenderEmployeeId(), m.getSenderName(),
                m.getType(), m.getContent(), m.getCreatedAt(), m.getLinkPath());
    }
}

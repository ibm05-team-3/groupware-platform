package com.goodlifecoder.groupware.messenger.event;

import com.goodlifecoder.groupware.messenger.dto.message.MessageResponse;

import java.util.List;
import java.util.UUID;

/** 메시지가 저장(커밋)되면 방 멤버 전원에게 푸시하기 위한 내부 이벤트. */
public record MessageCreatedEvent(UUID tenantId, List<Long> recipientEmployeeIds, MessageResponse message) {
}

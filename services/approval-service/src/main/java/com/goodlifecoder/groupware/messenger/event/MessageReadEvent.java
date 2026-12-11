package com.goodlifecoder.groupware.messenger.event;

import java.util.List;
import java.util.UUID;

/** 누군가 읽음 위치를 올렸을 때 방 멤버에게 알리기 위한 내부 이벤트. */
public record MessageReadEvent(UUID tenantId, List<Long> recipientEmployeeIds,
                               Long roomId, Long employeeId, Long lastReadMessageId) {
}

package com.goodlifecoder.groupware.messenger.event;

import java.util.List;
import java.util.UUID;

/** 방의 멤버가 바뀌었을 때(초대, 나가기) 이미 방에 있는 멤버의 화면이 방 정보를 다시 읽게 하는 내부 이벤트. */
public record RoomUpdatedEvent(UUID tenantId, List<Long> recipientEmployeeIds, Long roomId) {
}

package com.goodlifecoder.groupware.messenger.event;

import java.util.List;
import java.util.UUID;

/** 새 대화방이 만들어졌을 때 접속 중인 멤버의 방 목록을 갱신하게 하는 내부 이벤트. */
public record RoomCreatedEvent(UUID tenantId, List<Long> recipientEmployeeIds, Long roomId) {
}

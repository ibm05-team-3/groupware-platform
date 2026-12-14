package com.goodlifecoder.groupware.messenger.event;

import java.util.UUID;

/** 직원이 방에서 나갔을 때, 그 직원의 다른 탭·기기에서도 방이 사라지게 하는 내부 이벤트. */
public record RoomLeftEvent(UUID tenantId, Long employeeId, Long roomId) {
}

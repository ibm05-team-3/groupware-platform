package com.goodlifecoder.groupware.messenger.dto.room;

import com.goodlifecoder.groupware.messenger.domain.enums.RoomType;
import com.goodlifecoder.groupware.messenger.dto.message.MessageResponse;

import java.time.Instant;
import java.util.List;

/**
 * 대화방 응답.
 *
 * @param name        표시 이름. 그룹방은 방 이름, 1:1 방은 보는 사람 기준 상대 이름, SYSTEM 방은 "알림"
 * @param lastMessage 마지막 메시지 (없으면 null)
 * @param unreadCount 내가 아직 안 읽은 메시지 수 (내가 보낸 것 제외)
 */
public record RoomResponse(
        Long id,
        RoomType type,
        String name,
        List<RoomMemberResponse> members,
        MessageResponse lastMessage,
        long unreadCount,
        Instant lastMessageAt,
        Instant createdAt
) {
}

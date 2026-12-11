package com.goodlifecoder.groupware.messenger.dto.room;

/**
 * 방 멤버 (가입 시점 이름·부서 스냅샷).
 *
 * @param lastReadMessageId 이 멤버가 읽은 마지막 메시지 id. 화면이 내 메시지를 누가 읽었는지 계산하는 데 쓴다. 아직 안 읽었으면 0
 */
public record RoomMemberResponse(Long employeeId, String name, String departmentName, long lastReadMessageId) {
}

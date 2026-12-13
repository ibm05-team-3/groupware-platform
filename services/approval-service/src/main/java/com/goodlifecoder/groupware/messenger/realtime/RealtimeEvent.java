package com.goodlifecoder.groupware.messenger.realtime;

import com.goodlifecoder.groupware.messenger.dto.message.MessageResponse;

import java.util.Map;

/**
 * 서버 → 클라이언트 WebSocket 프레임. 항상 {"type": "...", "data": {...}} 모양의 JSON 텍스트다.
 *
 * type 목록
 * - ready        연결 직후 1번. data: {employeeId}
 * - message.new  새 메시지. data: MessageResponse
 * - read         누가 어디까지 읽었는지. data: {roomId, employeeId, lastReadMessageId}
 * - typing       입력 중 표시. data: {roomId, employeeId, name, typing}
 * - room.new     새 대화방에 초대됨. data: {roomId} (클라이언트가 GET /messenger/rooms/{id} 로 가져간다)
 * - room.updated 이미 들어가 있는 방의 멤버가 바뀜. data: {roomId} (클라이언트가 방 정보를 다시 읽는다)
 * - room.left    내가 이 방에서 나감(다른 탭·기기에서). data: {roomId} (클라이언트가 방을 목록에서 뺀다)
 * - pong         ping 응답
 * - error        잘못된 요청. data: {code, message}
 */
public record RealtimeEvent(String type, Object data) {

    public static RealtimeEvent ready(Long employeeId) {
        return new RealtimeEvent("ready", Map.of("employeeId", employeeId));
    }

    public static RealtimeEvent messageNew(MessageResponse message) {
        return new RealtimeEvent("message.new", message);
    }

    public static RealtimeEvent read(Long roomId, Long employeeId, Long lastReadMessageId) {
        return new RealtimeEvent("read",
                Map.of("roomId", roomId, "employeeId", employeeId, "lastReadMessageId", lastReadMessageId));
    }

    public static RealtimeEvent typing(Long roomId, Long employeeId, String name, boolean typing) {
        return new RealtimeEvent("typing",
                Map.of("roomId", roomId, "employeeId", employeeId, "name", name, "typing", typing));
    }

    public static RealtimeEvent roomNew(Long roomId) {
        return new RealtimeEvent("room.new", Map.of("roomId", roomId));
    }

    public static RealtimeEvent roomUpdated(Long roomId) {
        return new RealtimeEvent("room.updated", Map.of("roomId", roomId));
    }

    public static RealtimeEvent roomLeft(Long roomId) {
        return new RealtimeEvent("room.left", Map.of("roomId", roomId));
    }

    public static RealtimeEvent pong() {
        return new RealtimeEvent("pong", Map.of());
    }

    public static RealtimeEvent error(String code, String message) {
        return new RealtimeEvent("error", Map.of("code", code, "message", message));
    }
}

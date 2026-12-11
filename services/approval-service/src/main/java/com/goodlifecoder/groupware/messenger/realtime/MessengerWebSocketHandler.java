package com.goodlifecoder.groupware.messenger.realtime;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.goodlifecoder.groupware.messenger.config.MessengerProperties;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomMemberRepository;
import com.goodlifecoder.groupware.messenger.service.MessengerIdentity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 메신저 WebSocket 핸들러. 클라이언트가 보낼 수 있는 것은 아래 두 가지뿐이다.
 * - {"type":"ping"}                                 → {"type":"pong"}
 * - {"type":"typing","roomId":1,"typing":true}      → 같은 방 다른 멤버에게 typing 이벤트
 * 메시지 전송, 읽음 처리는 REST 로 한다. (요청마다 JWT 검증, 멱등성, 트랜잭션을 그대로 쓰기 위해)
 * 타이핑은 DB 에 저장하지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MessengerWebSocketHandler extends TextWebSocketHandler {

    /** 클라이언트 → 서버 프레임. 모르는 필드는 무시한다. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ClientEvent(String type, Long roomId, Boolean typing) {
    }

    private static final String ATTR_LAST_TYPING = "messenger.lastTyping";

    private final MessengerSessionRegistry registry;
    private final MessengerRoomMemberRepository memberRepository;
    private final RealtimeBroker broker;
    private final JsonMapper jsonMapper;
    private final MessengerProperties properties;

    @Override
    public void afterConnectionEstablished(WebSocketSession raw) {
        MessengerIdentity me = identity(raw);
        // 여러 스레드가 같은 세션에 쓰므로 감싼다. 느린 클라이언트는 한도를 넘으면 끊긴다.
        WebSocketSession session = new ConcurrentWebSocketSessionDecorator(
                raw, (int) properties.sendTimeLimit().toMillis(), properties.sendBufferSizeLimit());

        registry.add(me.tenantId(), me.employeeId(), session);
        reply(session, me, RealtimeEvent.ready(me.employeeId()));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        MessengerIdentity me = identity(session);

        if (session.getAttributes().get(MessengerSessionRegistry.ATTR_EXPIRES_AT) instanceof Instant exp
                && !exp.isAfter(Instant.now())) {
            closeQuietly(session, MessengerSessionRegistry.TOKEN_EXPIRED);
            return;
        }

        ClientEvent event;
        try {
            event = jsonMapper.readValue(message.getPayload(), ClientEvent.class);
        } catch (Exception ex) {
            reply(session, me, RealtimeEvent.error("INVALID_JSON", "올바른 JSON 이 아닙니다."));
            return;
        }
        if (event == null || event.type() == null) {
            reply(session, me, RealtimeEvent.error("INVALID_EVENT", "type 이 필요합니다."));
            return;
        }

        switch (event.type()) {
            case "ping" -> reply(session, me, RealtimeEvent.pong());
            case "typing" -> handleTyping(session, me, event);
            default -> reply(session, me, RealtimeEvent.error("UNKNOWN_TYPE", "지원하지 않는 이벤트입니다."));
        }
    }

    private void handleTyping(WebSocketSession session, MessengerIdentity me, ClientEvent event) {
        if (event.roomId() == null) {
            reply(session, me, RealtimeEvent.error("INVALID_EVENT", "roomId 가 필요합니다."));
            return;
        }
        boolean typing = event.typing() == null || event.typing();

        // "입력 중" 은 너무 자주 오면 무시한다. 입력 멈춤(typing=false)은 항상 통과시킨다.
        if (typing && isTooFrequent(session, event.roomId())) {
            return;
        }

        // 방 멤버 조회 한 번으로 "내가 멤버인지"와 "받을 사람"을 함께 얻는다. (타 테넌트 방은 tenant_id 로 걸러진다)
        List<Long> memberIds = memberRepository.findEmployeeIdsByRoom(me.tenantId(), event.roomId());
        if (!memberIds.contains(me.employeeId())) {
            reply(session, me, RealtimeEvent.error("ROOM_NOT_FOUND", "대화방을 찾을 수 없습니다."));
            return;
        }
        List<Long> others = memberIds.stream().filter(id -> !id.equals(me.employeeId())).toList();
        broker.publish(me.tenantId(), others, RealtimeEvent.typing(event.roomId(), me.employeeId(), me.name(), typing));
    }

    @SuppressWarnings("unchecked")
    private boolean isTooFrequent(WebSocketSession session, Long roomId) {
        Map<Long, Long> last = (Map<Long, Long>) session.getAttributes()
                .computeIfAbsent(ATTR_LAST_TYPING, k -> new ConcurrentHashMap<Long, Long>());
        long now = System.nanoTime();
        Long previous = last.get(roomId);
        if (previous != null && now - previous < properties.typingMinInterval().toNanos()) {
            return true;
        }
        last.put(roomId, now);
        return false;
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        MessengerIdentity me = identityOrNull(session);
        if (me == null) {
            return;
        }
        registry.remove(me.tenantId(), me.employeeId(), session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.debug("메신저 WebSocket 전송 오류. sessionId={}", session.getId(), exception);
        closeQuietly(session, CloseStatus.SERVER_ERROR);
    }

    private void reply(WebSocketSession session, MessengerIdentity me, RealtimeEvent event) {
        registry.sendToSession(me.tenantId(), me.employeeId(), session.getId(), jsonMapper.writeValueAsString(event));
    }

    private static MessengerIdentity identity(WebSocketSession session) {
        MessengerIdentity me = identityOrNull(session);
        if (me == null) {
            throw new IllegalStateException("핸드셰이크에서 신원이 설정되지 않은 연결입니다.");
        }
        return me;
    }

    private static MessengerIdentity identityOrNull(WebSocketSession session) {
        return session.getAttributes().get(MessengerSessionRegistry.ATTR_IDENTITY) instanceof MessengerIdentity me ? me : null;
    }

    private static void closeQuietly(WebSocketSession session, CloseStatus status) {
        try {
            session.close(status);
        } catch (Exception ignored) {
            // 이미 닫힘
        }
    }
}

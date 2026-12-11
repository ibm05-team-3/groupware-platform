package com.goodlifecoder.groupware.messenger.realtime;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 이 파드에 붙은 WebSocket 연결 목록. (tenantId, employeeId) 하나에 연결이 여러 개일 수 있다. (탭, 기기)
 * 등록하는 세션은 ConcurrentWebSocketSessionDecorator 로 감싼 것이어야 한다.
 * 여러 스레드(요청 스레드, 스케줄러)가 같은 세션에 동시에 쓰기 때문이다.
 */
@Slf4j
@Component
public class MessengerSessionRegistry {

    /** 핸드셰이크에서 넣어 두는 세션 속성 이름 */
    public static final String ATTR_IDENTITY = "messenger.identity";
    public static final String ATTR_EXPIRES_AT = "messenger.expiresAt";

    public static final CloseStatus TOKEN_EXPIRED = new CloseStatus(4401, "TOKEN_EXPIRED");

    private record Key(UUID tenantId, Long employeeId) {
    }

    private final Map<Key, Map<String, WebSocketSession>> sessions = new ConcurrentHashMap<>();
    private final AtomicInteger total = new AtomicInteger();

    public MessengerSessionRegistry(MeterRegistry meterRegistry) {
        // 활성 연결 수. 장기 연결이 결재 API 와 같은 파드·스레드를 쓰므로 지켜봐야 한다.
        Gauge.builder("messenger.ws.sessions", total, AtomicInteger::get)
                .description("현재 파드의 메신저 WebSocket 연결 수")
                .register(meterRegistry);
    }

    /** @return 이 직원의 첫 연결이면 true (접속 상태가 오프라인 → 온라인으로 바뀐다) */
    public boolean add(UUID tenantId, Long employeeId, WebSocketSession session) {
        boolean[] first = {false};
        sessions.compute(new Key(tenantId, employeeId), (k, current) -> {
            Map<String, WebSocketSession> map = current != null ? current : new ConcurrentHashMap<>();
            first[0] = map.isEmpty();
            map.put(session.getId(), session);
            return map;
        });
        total.incrementAndGet();
        return first[0];
    }

    /** @return 이 직원의 마지막 연결이 사라졌으면 true (온라인 → 오프라인) */
    public boolean remove(UUID tenantId, Long employeeId, String sessionId) {
        boolean[] removed = {false};
        boolean[] last = {false};
        sessions.computeIfPresent(new Key(tenantId, employeeId), (k, map) -> {
            removed[0] = map.remove(sessionId) != null;
            last[0] = removed[0] && map.isEmpty();
            return map.isEmpty() ? null : map;
        });
        if (removed[0]) {
            total.decrementAndGet();
        }
        return last[0];
    }

    public boolean isOnline(UUID tenantId, Long employeeId) {
        Map<String, WebSocketSession> map = sessions.get(new Key(tenantId, employeeId));
        return map != null && !map.isEmpty();
    }

    /** 이 직원의 모든 연결에 보낸다. 느리거나 깨진 연결은 끊는다. */
    public void send(UUID tenantId, Long employeeId, String json) {
        Map<String, WebSocketSession> map = sessions.get(new Key(tenantId, employeeId));
        if (map == null) {
            return;
        }
        for (WebSocketSession session : map.values()) {
            sendTo(session, json);
        }
    }

    /** 요청한 연결 하나에만 답한다. */
    public void sendToSession(UUID tenantId, Long employeeId, String sessionId, String json) {
        Map<String, WebSocketSession> map = sessions.get(new Key(tenantId, employeeId));
        WebSocketSession session = map == null ? null : map.get(sessionId);
        if (session != null) {
            sendTo(session, json);
        }
    }

    private void sendTo(WebSocketSession session, String json) {
        try {
            if (session.isOpen()) {
                session.sendMessage(new TextMessage(json));
            }
        } catch (Exception ex) {
            // 전송 시간·버퍼 한도 초과(SessionLimitExceededException)나 이미 끊긴 연결. 연결을 정리하고 넘어간다.
            log.debug("메신저 WebSocket 전송 실패, 연결을 닫습니다. sessionId={}", session.getId(), ex);
            closeQuietly(session, CloseStatus.SESSION_NOT_RELIABLE);
        }
    }

    /** 토큰 만료 시각이 지난 연결을 닫는다. 클라이언트는 토큰을 새로 받아 다시 연결한다. */
    public int closeExpired(Instant now) {
        List<WebSocketSession> expired = new ArrayList<>();
        sessions.values().forEach(map -> map.values().forEach(s -> {
            Object exp = s.getAttributes().get(ATTR_EXPIRES_AT);
            if (exp instanceof Instant at && !at.isAfter(now)) {
                expired.add(s);
            }
        }));
        expired.forEach(s -> closeQuietly(s, TOKEN_EXPIRED));
        return expired.size();
    }

    private static void closeQuietly(WebSocketSession session, CloseStatus status) {
        try {
            session.close(status);
        } catch (Exception ignored) {
            // 이미 닫힘
        }
    }
}

package com.goodlifecoder.groupware.messenger.realtime;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MessengerSessionRegistryTest {

    private static final UUID TENANT_A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_B = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final MessengerSessionRegistry registry = new MessengerSessionRegistry(meters);

    private static WebSocketSession session(String id, Instant expiresAt) throws Exception {
        WebSocketSession s = mock(WebSocketSession.class);
        Map<String, Object> attributes = new HashMap<>();
        if (expiresAt != null) {
            attributes.put(MessengerSessionRegistry.ATTR_EXPIRES_AT, expiresAt);
        }
        when(s.getId()).thenReturn(id);
        when(s.isOpen()).thenReturn(true);
        when(s.getAttributes()).thenReturn(attributes);
        return s;
    }

    @Test
    void 첫_연결과_마지막_연결만_접속_상태_변경으로_본다() throws Exception {
        assertThat(registry.add(TENANT_A, 1L, session("s1", null))).isTrue();
        assertThat(registry.add(TENANT_A, 1L, session("s2", null))).isFalse(); // 같은 사람의 두 번째 탭

        assertThat(registry.remove(TENANT_A, 1L, "s1")).isFalse();
        assertThat(registry.isOnline(TENANT_A, 1L)).isTrue();
        assertThat(registry.remove(TENANT_A, 1L, "s2")).isTrue();
        assertThat(registry.isOnline(TENANT_A, 1L)).isFalse();
    }

    @Test
    void 이미_빠진_연결을_다시_remove_해도_접속_종료로_세지_않는다() throws Exception {
        registry.add(TENANT_A, 1L, session("s1", null));
        assertThat(registry.remove(TENANT_A, 1L, "s1")).isTrue();
        assertThat(registry.remove(TENANT_A, 1L, "s1")).isFalse();
    }

    @Test
    void 같은_employeeId_라도_다른_회사_연결에는_전달되지_않는다() throws Exception {
        WebSocketSession a = session("a", null);
        WebSocketSession b = session("b", null);
        registry.add(TENANT_A, 1L, a);
        registry.add(TENANT_B, 1L, b);

        registry.send(TENANT_A, 1L, "{\"type\":\"pong\"}");

        verify(a).sendMessage(any(TextMessage.class));
        verify(b, never()).sendMessage(any());
        assertThat(registry.isOnline(TENANT_A, 1L)).isTrue();
        assertThat(registry.isOnline(TENANT_A, 2L)).isFalse();
    }

    @Test
    void 토큰이_만료된_연결만_닫는다() throws Exception {
        WebSocketSession expired = session("old", Instant.now().minusSeconds(1));
        WebSocketSession alive = session("new", Instant.now().plusSeconds(600));
        registry.add(TENANT_A, 1L, expired);
        registry.add(TENANT_A, 2L, alive);

        int closed = registry.closeExpired(Instant.now());

        assertThat(closed).isEqualTo(1);
        verify(expired).close(MessengerSessionRegistry.TOKEN_EXPIRED);
        verify(alive, never()).close(any());
    }

    @Test
    void 활성_연결_수_게이지가_갱신된다() throws Exception {
        registry.add(TENANT_A, 1L, session("s1", null));
        registry.add(TENANT_A, 2L, session("s2", null));
        registry.remove(TENANT_A, 1L, "s1");

        assertThat(meters.get("messenger.ws.sessions").gauge().value()).isEqualTo(1.0);
    }
}

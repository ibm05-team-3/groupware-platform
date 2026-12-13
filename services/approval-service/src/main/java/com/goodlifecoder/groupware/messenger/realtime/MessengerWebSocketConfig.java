package com.goodlifecoder.groupware.messenger.realtime;

import com.goodlifecoder.groupware.messenger.config.MessengerProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

/**
 * WebSocket 엔드포인트 등록. 게이트웨이를 거치면 ws(s)://호스트/approval-service/messenger/ws 이다.
 * (게이트웨이에는 lb:ws:// 라우트가 따로 필요하다. api-gateway application.yaml 참고)
 */
@Configuration
@EnableWebSocket
@EnableScheduling // 토큰 만료 연결 정리 (SessionExpiryJob)
@RequiredArgsConstructor
public class MessengerWebSocketConfig implements WebSocketConfigurer {

    public static final String WS_PATH = "/messenger/ws";

    private final MessengerWebSocketHandler handler;
    private final MessengerHandshakeInterceptor handshakeInterceptor;
    private final MessengerProperties properties;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, WS_PATH)
                .addInterceptors(handshakeInterceptor)
                // 쿠키 인증이라 Origin 을 명시한 목록(서브도메인 패턴 가능)으로만 연다. 비어 있으면 같은 Origin 만 허용된다.
                .setAllowedOriginPatterns(properties.allowedOrigins().toArray(String[]::new));
    }

    @Bean
    public ServletServerContainerFactoryBean messengerWebSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(properties.maxClientMessageBytes());
        container.setMaxBinaryMessageBufferSize(properties.maxClientMessageBytes());
        container.setMaxSessionIdleTimeout(properties.idleTimeout().toMillis());
        return container;
    }
}

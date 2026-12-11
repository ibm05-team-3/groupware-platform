package com.goodlifecoder.groupware.messenger.realtime;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** 토큰 만료 시각이 지난 WebSocket 연결을 닫는다. (클라이언트는 close code 4401 을 받으면 토큰을 갱신해 재연결) */
@Slf4j
@Component
@RequiredArgsConstructor
public class SessionExpiryJob {

    private final MessengerSessionRegistry registry;

    @Scheduled(fixedDelayString = "${app.messenger.expiry-sweep-delay:15000}")
    public void closeExpiredSessions() {
        int closed = registry.closeExpired(Instant.now());
        if (closed > 0) {
            log.info("토큰이 만료된 메신저 연결 {}개를 닫았습니다.", closed);
        }
    }
}

package com.goodlifecoder.groupware.messenger.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * 메신저 설정 (app.messenger.*).
 *
 * @param allowedOrigins     WebSocket 접속을 허용하는 브라우저 Origin 목록. 서브도메인 패턴 가능 (예: http://*.lvh.me:5173).
 *                           쿠키로 인증하므로 "*" 를 쓰면 다른 사이트에서 로그인된 사용자의 연결을 가로챌 수 있다(CSWSH).
 *                           비어 있으면 Spring 기본 동작(같은 Origin 만 허용)이라 게이트웨이 뒤에서는 접속이 막힌다.
 * @param maxGroupMembers    그룹방 최대 인원 (본인 포함)
 * @param identityCacheTtl   토큰 → 직원 정보(hr 조회) 캐시 유지 시간
 * @param typingMinInterval  같은 방에서 타이핑 이벤트를 받아들이는 최소 간격. 더 짧게 오면 무시한다.
 * @param sendTimeLimit      세션 하나에 메시지 하나를 쓰는 데 허용하는 시간 (느린 클라이언트 차단)
 * @param sendBufferSizeLimit 세션별 보낼 대기 버퍼 한도(바이트). 넘으면 연결을 끊는다.
 * @param maxClientMessageBytes 클라이언트가 보내는 WebSocket 텍스트 프레임 최대 크기
 * @param idleTimeout        이 시간 동안 아무 프레임도 오지 않으면 연결을 끊는다. 클라이언트는 이보다 짧은 주기로 ping 을 보낸다.
 */
@ConfigurationProperties("app.messenger")
public record MessengerProperties(
        List<String> allowedOrigins,
        Integer maxGroupMembers,
        Duration identityCacheTtl,
        Duration typingMinInterval,
        Duration sendTimeLimit,
        Integer sendBufferSizeLimit,
        Integer maxClientMessageBytes,
        Duration idleTimeout
) {
    public MessengerProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
        maxGroupMembers = maxGroupMembers == null ? 200 : maxGroupMembers;
        identityCacheTtl = identityCacheTtl == null ? Duration.ofMinutes(5) : identityCacheTtl;
        typingMinInterval = typingMinInterval == null ? Duration.ofMillis(500) : typingMinInterval;
        sendTimeLimit = sendTimeLimit == null ? Duration.ofSeconds(5) : sendTimeLimit;
        sendBufferSizeLimit = sendBufferSizeLimit == null ? 256 * 1024 : sendBufferSizeLimit;
        maxClientMessageBytes = maxClientMessageBytes == null ? 4 * 1024 : maxClientMessageBytes;
        idleTimeout = idleTimeout == null ? Duration.ofSeconds(90) : idleTimeout;
    }
}

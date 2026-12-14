package com.goodlifecoder.groupware.messenger.realtime;

import java.util.Collection;
import java.util.UUID;

/**
 * 실시간 이벤트를 "테넌트 + 직원" 단위로 전달하는 경계.
 * 서비스 로직과 DB 는 이 인터페이스만 알고, 연결이 어디에 있는지(이 파드인지 다른 파드인지)는 구현이 맡는다.
 *
 * - LocalRealtimeBroker : 이 파드에 붙은 연결에만 보낸다. (현재 구현, 파드 1개일 때 완전하다)
 * - 다음 단계 : Redis pub/sub 구현. 채널명은 messenger:{tenantId}, 수신한 파드가 자기 연결에 전달한다.
 *   푸시가 유실돼도 DB 가 원본이므로 클라이언트가 재연결 때 ?after=lastMessageId 로 보충한다.
 */
public interface RealtimeBroker {

    void publish(UUID tenantId, Collection<Long> employeeIds, RealtimeEvent event);
}

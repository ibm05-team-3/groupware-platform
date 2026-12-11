package com.goodlifecoder.groupware.messenger.realtime;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Collection;
import java.util.UUID;

/** 이 파드에 붙은 연결에만 전달하는 구현. 파드가 2개 이상이 되면 Redis 구현으로 바꿔야 한다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class LocalRealtimeBroker implements RealtimeBroker {

    private final MessengerSessionRegistry registry;
    private final JsonMapper jsonMapper;

    @Override
    public void publish(UUID tenantId, Collection<Long> employeeIds, RealtimeEvent event) {
        if (employeeIds.isEmpty()) {
            return;
        }
        String json = jsonMapper.writeValueAsString(event); // 한 번만 직렬화해서 모두에게 보낸다.
        for (Long employeeId : employeeIds) {
            registry.send(tenantId, employeeId, json);
        }
    }
}

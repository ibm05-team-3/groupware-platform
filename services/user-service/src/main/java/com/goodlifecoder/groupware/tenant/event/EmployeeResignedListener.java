package com.goodlifecoder.groupware.tenant.event;

import com.goodlifecoder.groupware.tenant.service.EmployeeResignedReleaseService;
import com.goodlifecoder.groupware.tenant.service.EmployeeResignedReleaseService.InvalidResignedEventException;
import com.google.protobuf.InvalidProtocolBufferException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * hr.employee.resigned 를 받아 그 테넌트 소속을 끊는다.
 * spring.kafka.bootstrap-servers 가 없으면 빈을 만들지 않는다. 브로커 없이 기동하면 요청이 멈춘다.
 * 읽을 수 없는 메시지는 로그만 남긴다. 파티션의 다음 퇴사까지 막지 않기 위해서다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnExpression("T(org.springframework.util.StringUtils).hasText('${spring.kafka.bootstrap-servers:}')")
public class EmployeeResignedListener {

    static final String TOPIC = "hr.employee.resigned";

    private final EmployeeResignedReleaseService releaseService;

    @KafkaListener(topics = TOPIC, groupId = "user-service")
    public void onResigned(byte[] payload) {
        EmployeeResigned message;
        try {
            message = EmployeeResigned.parseFrom(payload);
        } catch (InvalidProtocolBufferException ex) {
            log.error("퇴사 멤버십 해제 요청을 읽지 못했습니다.", ex);
            return;
        }
        try {
            releaseService.release(message.getEventId(), message.getTenantId(), message.getUserId());
        } catch (InvalidResignedEventException ex) {
            log.error("퇴사 멤버십 해제 요청의 식별자가 없습니다. eventId={}", message.getEventId());
        }
    }
}

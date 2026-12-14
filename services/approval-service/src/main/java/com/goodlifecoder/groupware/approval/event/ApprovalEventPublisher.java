package com.goodlifecoder.groupware.approval.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 결재 최종 승인 이벤트를 Kafka 토픽으로 비동기 발행하는 퍼블리셔.
 * - 토픽: approval.document.approved
 * - 메시지 키: "{tenantId}:{documentId}" (같은 문서의 이벤트 순서를 동일 파티션에 보장)
 * - 발행 시점: DB 트랜잭션이 정상 커밋된 직후(AFTER_COMMIT)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApprovalEventPublisher {

    /** 결재 최종 승인 이벤트 Kafka 토픽명 */
    public static final String TOPIC_DOCUMENT_APPROVED = "approval.document.approved";

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 최종 승인 트랜잭션이 커밋된 뒤 Kafka로 JSON 페이로드를 전송한다.
     * Kafka 일시 장애가 발생하더라도 이미 완료된 전자결재 승인 응답이 실패하지 않도록 로그만 남긴다.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onDocumentApproved(DocumentApprovedEvent event) {
        String key = event.tenantId() + ":" + event.documentId();
        String payload = toJson(event);
        if (payload == null) {
            return;
        }

        try {
            kafkaTemplate.send(TOPIC_DOCUMENT_APPROVED, key, payload)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("Kafka 승인 이벤트 전송 실패. topic={}, key={}, formCode={}",
                                    TOPIC_DOCUMENT_APPROVED, key, event.formCode(), ex);
                        } else {
                            log.info("Kafka 승인 이벤트 전송 완료. topic={}, key={}, formCode={}",
                                    TOPIC_DOCUMENT_APPROVED, key, event.formCode());
                        }
                    });
        } catch (RuntimeException ex) {
            log.error("Kafka 승인 이벤트 발행 요청 실패. topic={}, key={}", TOPIC_DOCUMENT_APPROVED, key, ex);
        }
    }

    /**
     * 외부 직렬화 모듈 의존성 없이 안전하게 JSON 문자열을 생성하기 위해
     * UUID와 Instant를 표준 문자열(ISO-8601)로 변환한 맵을 직렬화한다.
     */
    private String toJson(DocumentApprovedEvent event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", event.tenantId().toString());
        body.put("documentId", event.documentId());
        body.put("docNo", event.docNo());
        body.put("formCode", event.formCode());
        body.put("drafterEmployeeId", event.drafterEmployeeId());
        body.put("formData", event.formData());
        body.put("approvedAt", event.approvedAt().toString());
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            log.error("Kafka 승인 이벤트 JSON 직렬화 실패. documentId={}", event.documentId(), ex);
            return null;
        }
    }
}
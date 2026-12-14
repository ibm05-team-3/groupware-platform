package com.goodlifecoder.groupware.approval.event;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * 결재 문서가 최종 승인(APPROVED)되었을 때 발행하는 스프링 내부 도메인 이벤트.
 * 트랜잭션 커밋 완료 후 ApprovalEventPublisher가 이를 받아 Kafka 토픽으로 전송한다.
 *
 * @param tenantId          회사(테넌트) 식별자 (Kafka 메시지 필수 포함 — docs/서비스-공통-규칙.md)
 * @param documentId        승인된 결재 문서 ID
 * @param docNo             문서번호 (예: VAC-202612-0001)
 * @param formCode          양식 코드 (예: VAC — 구독 서비스가 처리 대상 양식을 판별하는 키)
 * @param drafterEmployeeId 기안자 직원 ID (hr-service employees.id)
 * @param formData          양식 입력값 JSON (휴가 신청서의 경우 leave_type, start_date, end_date, days 포함)
 * @param approvedAt        최종 승인 완료 시각 (UTC)
 */
public record DocumentApprovedEvent(
        UUID tenantId,
        Long documentId,
        String docNo,
        String formCode,
        Long drafterEmployeeId,
        Map<String, Object> formData,
        Instant approvedAt
) {
}
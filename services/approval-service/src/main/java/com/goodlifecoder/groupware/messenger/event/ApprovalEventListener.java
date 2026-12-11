package com.goodlifecoder.groupware.messenger.event;

import com.goodlifecoder.groupware.approval.event.ApprovalRequestedEvent;
import com.goodlifecoder.groupware.approval.event.DocumentDecidedEvent;
import com.goodlifecoder.groupware.messenger.service.SystemNotification;
import com.goodlifecoder.groupware.messenger.service.SystemNotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 결재 이벤트를 받아 직원 알림방에 메시지를 넣는다. messenger 가 approval 을 아는 유일한 곳이다.
 * (MessengerArchitectureTest 가 이 패키지 밖에서 approval 을 쓰지 못하게 막는다)
 *
 * - 결재 차례가 됨      → 그 결재자에게 "결재 요청이 도착했습니다"
 * - 최종 승인 / 반려    → 기안자에게 결과
 *
 * 결재 트랜잭션이 커밋된 뒤에만 실행되고, 실패해도 로그만 남긴다. 결재 처리 결과에는 영향이 없다.
 * 알림은 유실될 수 있지만 결재함에서 같은 내용을 볼 수 있어서, 재시도 큐까지는 두지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApprovalEventListener {

    static final String SENDER_NAME = "결재";
    private static final int MAX_TITLE = 100;
    private static final int MAX_COMMENT = 300;

    private final SystemNotificationService notifications;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(ApprovalRequestedEvent event) {
        safely("approval.requested", event.tenantId(), event.documentId(), () ->
                notifications.deliver(new SystemNotification(
                        event.tenantId(),
                        event.approverEmployeeId(),
                        event.approverName(),
                        event.approverDepartmentName(),
                        SENDER_NAME,
                        requestedText(event),
                        linkOf(event.documentId()))));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(DocumentDecidedEvent event) {
        safely("approval.decided", event.tenantId(), event.documentId(), () ->
                notifications.deliver(new SystemNotification(
                        event.tenantId(),
                        event.drafterEmployeeId(),
                        event.drafterName(),
                        event.drafterDepartmentName(),
                        SENDER_NAME,
                        decidedText(event),
                        linkOf(event.documentId()))));
    }

    static String requestedText(ApprovalRequestedEvent e) {
        StringBuilder text = new StringBuilder("결재 요청이 도착했습니다.\n");
        text.append(documentLine(e.formName(), e.title(), e.docNo())).append('\n');
        text.append("기안자: ").append(e.drafterName());
        if (e.drafterDepartmentName() != null && !e.drafterDepartmentName().isBlank()) {
            text.append(" · ").append(e.drafterDepartmentName());
        }
        return text.toString();
    }

    static String decidedText(DocumentDecidedEvent e) {
        boolean approved = e.decision() == DocumentDecidedEvent.Decision.APPROVED;
        StringBuilder text = new StringBuilder(approved ? "결재가 최종 승인되었습니다.\n" : "결재가 반려되었습니다.\n");
        text.append(documentLine(e.formName(), e.title(), e.docNo()));
        if (e.actorName() != null && !e.actorName().isBlank()) {
            text.append('\n').append(approved ? "승인자: " : "반려자: ").append(e.actorName());
        }
        // 반려 사유는 기안자가 다음 행동(재기안)을 정하는 데 필요하다. 승인 의견은 길고 형식적이라 넣지 않는다.
        if (!approved && e.comment() != null && !e.comment().isBlank()) {
            text.append("\n사유: ").append(clip(e.comment(), MAX_COMMENT));
        }
        return text.toString();
    }

    /** "[휴가 신청서] 연차 사용 신청 (VAC-202612-0001)" 모양. 문서번호는 상신된 문서에만 있다. */
    private static String documentLine(String formName, String title, String docNo) {
        StringBuilder line = new StringBuilder();
        if (formName != null && !formName.isBlank()) {
            line.append('[').append(formName).append("] ");
        }
        line.append(clip(title, MAX_TITLE));
        if (docNo != null && !docNo.isBlank()) {
            line.append(" (").append(docNo).append(')');
        }
        return line.toString();
    }

    private static String linkOf(Long documentId) {
        return "/approvals/documents/" + documentId;
    }

    private static String clip(String value, int max) {
        if (value == null) {
            return "";
        }
        String text = value.strip();
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }

    private void safely(String type, Object tenantId, Long documentId, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ex) {
            log.warn("결재 알림 저장 실패. type={}, tenantId={}, documentId={}", type, tenantId, documentId, ex);
        }
    }
}

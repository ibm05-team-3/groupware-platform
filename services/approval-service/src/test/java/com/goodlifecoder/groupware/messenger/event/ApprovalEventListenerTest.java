package com.goodlifecoder.groupware.messenger.event;

import com.goodlifecoder.groupware.approval.event.ApprovalRequestedEvent;
import com.goodlifecoder.groupware.approval.event.DocumentDecidedEvent;
import com.goodlifecoder.groupware.messenger.service.SystemNotification;
import com.goodlifecoder.groupware.messenger.service.SystemNotificationService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ApprovalEventListenerTest {

    private static final UUID TENANT = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final SystemNotificationService notifications = mock(SystemNotificationService.class);
    private final ApprovalEventListener listener = new ApprovalEventListener(notifications);

    private static ApprovalRequestedEvent requested() {
        return new ApprovalRequestedEvent(TENANT, 100L, "VAC-202612-0001", "휴가 신청서", "연차 사용 신청",
                10L, "김민서", "영업팀", 101L, "이수진", "영업팀");
    }

    private static DocumentDecidedEvent decided(DocumentDecidedEvent.Decision decision, String actor, String comment) {
        return new DocumentDecidedEvent(TENANT, 100L, "VAC-202612-0001", "휴가 신청서", "연차 사용 신청",
                10L, "김민서", "영업팀", decision, actor, comment);
    }

    private SystemNotification delivered() {
        ArgumentCaptor<SystemNotification> captor = ArgumentCaptor.forClass(SystemNotification.class);
        verify(notifications).deliver(captor.capture());
        return captor.getValue();
    }

    @Test
    void 결재_차례가_된_결재자에게_문서로_가는_링크가_있는_알림이_간다() {
        listener.on(requested());

        SystemNotification n = delivered();
        assertThat(n.tenantId()).isEqualTo(TENANT);
        assertThat(n.recipientEmployeeId()).isEqualTo(101L);
        assertThat(n.recipientName()).isEqualTo("이수진");
        assertThat(n.senderName()).isEqualTo("결재");
        assertThat(n.linkPath()).isEqualTo("/approvals/documents/100");
        assertThat(n.content()).isEqualTo(
                "결재 요청이 도착했습니다.\n[휴가 신청서] 연차 사용 신청 (VAC-202612-0001)\n기안자: 김민서 · 영업팀");
    }

    @Test
    void 최종_승인_결과는_기안자에게_간다() {
        listener.on(decided(DocumentDecidedEvent.Decision.APPROVED, "박준호", "최종 승인"));

        SystemNotification n = delivered();
        assertThat(n.recipientEmployeeId()).isEqualTo(10L);
        assertThat(n.recipientName()).isEqualTo("김민서");
        assertThat(n.linkPath()).isEqualTo("/approvals/documents/100");
        // 승인 의견은 본문에 넣지 않는다.
        assertThat(n.content()).isEqualTo(
                "결재가 최종 승인되었습니다.\n[휴가 신청서] 연차 사용 신청 (VAC-202612-0001)\n승인자: 박준호");
    }

    @Test
    void 반려_결과는_기안자에게_반려자와_사유가_함께_간다() {
        listener.on(decided(DocumentDecidedEvent.Decision.REJECTED, "이수진", "일정 조정 필요"));

        SystemNotification n = delivered();
        assertThat(n.recipientEmployeeId()).isEqualTo(10L);
        assertThat(n.content()).isEqualTo(
                "결재가 반려되었습니다.\n[휴가 신청서] 연차 사용 신청 (VAC-202612-0001)\n반려자: 이수진\n사유: 일정 조정 필요");
    }

    @Test
    void 긴_반려_사유와_제목은_잘려서_본문이_한도를_넘지_않는다() {
        DocumentDecidedEvent event = new DocumentDecidedEvent(TENANT, 100L, "VAC-202612-0001", "휴가 신청서",
                "제".repeat(200), 10L, "김민서", "영업팀", DocumentDecidedEvent.Decision.REJECTED,
                "이수진", "사".repeat(2000));

        String text = ApprovalEventListener.decidedText(event);

        assertThat(text.length()).isLessThan(600);
        assertThat(text).contains("…");
    }

    @Test
    void 문서번호나_부서가_없어도_본문이_깨지지_않는다() {
        ApprovalRequestedEvent event = new ApprovalRequestedEvent(TENANT, 100L, null, "휴가 신청서", "연차",
                10L, "김민서", null, 101L, "이수진", null);

        assertThat(ApprovalEventListener.requestedText(event))
                .isEqualTo("결재 요청이 도착했습니다.\n[휴가 신청서] 연차\n기안자: 김민서");
    }

    @Test
    void 알림_저장이_실패해도_예외가_밖으로_나가지_않는다() {
        doThrow(new IllegalStateException("db down")).when(notifications).deliver(any(SystemNotification.class));

        assertThatCode(() -> listener.on(requested())).doesNotThrowAnyException();
        assertThatCode(() -> listener.on(decided(DocumentDecidedEvent.Decision.APPROVED, "박준호", null)))
                .doesNotThrowAnyException();
    }
}

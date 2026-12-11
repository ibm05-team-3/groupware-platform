package com.goodlifecoder.groupware.messenger.realtime;

import com.goodlifecoder.groupware.messenger.event.MessageCreatedEvent;
import com.goodlifecoder.groupware.messenger.event.MessageReadEvent;
import com.goodlifecoder.groupware.messenger.event.RoomCreatedEvent;
import com.goodlifecoder.groupware.messenger.event.RoomLeftEvent;
import com.goodlifecoder.groupware.messenger.event.RoomUpdatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

/**
 * 메시지·읽음·방 생성이 커밋된 뒤 실시간 푸시로 내보낸다.
 * 푸시가 실패해도 이미 끝난 저장 요청은 실패하지 않고 로그만 남긴다. DB 가 원본이고,
 * 클라이언트는 재연결할 때 ?after= 로 놓친 것을 가져간다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MessengerRealtimeListener {

    private final RealtimeBroker broker;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(MessageCreatedEvent event) {
        safely("message.new", () ->
                broker.publish(event.tenantId(), event.recipientEmployeeIds(), RealtimeEvent.messageNew(event.message())));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(MessageReadEvent event) {
        safely("read", () -> broker.publish(event.tenantId(), event.recipientEmployeeIds(),
                RealtimeEvent.read(event.roomId(), event.employeeId(), event.lastReadMessageId())));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(RoomCreatedEvent event) {
        safely("room.new", () ->
                broker.publish(event.tenantId(), event.recipientEmployeeIds(), RealtimeEvent.roomNew(event.roomId())));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(RoomUpdatedEvent event) {
        safely("room.updated", () ->
                broker.publish(event.tenantId(), event.recipientEmployeeIds(), RealtimeEvent.roomUpdated(event.roomId())));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(RoomLeftEvent event) {
        safely("room.left", () ->
                broker.publish(event.tenantId(), List.of(event.employeeId()), RealtimeEvent.roomLeft(event.roomId())));
    }

    private void safely(String type, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ex) {
            log.warn("메신저 실시간 푸시 실패. type={}", type, ex);
        }
    }
}

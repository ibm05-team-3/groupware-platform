package com.goodlifecoder.groupware.messenger.service;

import com.goodlifecoder.groupware.messenger.domain.entity.MessengerMessage;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoom;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoomMember;
import com.goodlifecoder.groupware.messenger.dto.message.MessageResponse;
import com.goodlifecoder.groupware.messenger.event.MessageCreatedEvent;
import com.goodlifecoder.groupware.messenger.repository.MessengerMessageRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomMemberRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/**
 * 직원 개인 알림방(SYSTEM)에 알림 메시지를 넣는다. 알림방은 직원마다 하나이고, 처음 알림이 갈 때 만든다.
 *
 * 결재 이벤트의 AFTER_COMMIT 리스너에서 호출된다. 그 시점에는 결재 트랜잭션이 이미 끝났지만 스레드에는 그
 * 트랜잭션이 아직 묶여 있어서, 그냥 쓰면 커밋되지 않는다. 그래서 항상 새 트랜잭션(REQUIRES_NEW)으로 쓴다.
 * 알림 저장이 실패해도 결재 처리 결과에는 영향이 없다. (호출하는 리스너가 예외를 로그로만 남긴다)
 */
@Service
public class SystemNotificationService {

    static final int MAX_CONTENT_LENGTH = 4000;
    private static final int MAX_NAME_LENGTH = 50;
    private static final int MAX_DEPARTMENT_LENGTH = 100;
    private static final int MAX_LINK_LENGTH = 200;
    private static final String UNKNOWN_NAME = "(알 수 없음)";

    private final MessengerRoomRepository roomRepository;
    private final MessengerRoomMemberRepository memberRepository;
    private final MessengerMessageRepository messageRepository;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;

    public SystemNotificationService(MessengerRoomRepository roomRepository,
                                     MessengerRoomMemberRepository memberRepository,
                                     MessengerMessageRepository messageRepository,
                                     ApplicationEventPublisher events,
                                     PlatformTransactionManager transactionManager) {
        this.roomRepository = roomRepository;
        this.memberRepository = memberRepository;
        this.messageRepository = messageRepository;
        this.events = events;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 알림을 저장하고, 커밋되면 받는 직원의 접속 중인 화면에 푸시한다. */
    public void deliver(SystemNotification notification) {
        try {
            tx.executeWithoutResult(status -> write(notification));
        } catch (DataIntegrityViolationException ex) {
            // 같은 직원의 알림방이 동시에 만들어진 경우 (uq_messenger_rooms_tenant_dm).
            // 이 트랜잭션은 롤백됐고 방은 이미 있으니, 한 번만 다시 시도하면 기존 방에 들어간다.
            tx.executeWithoutResult(status -> write(notification));
        }
    }

    private void write(SystemNotification n) {
        UUID tenantId = n.tenantId();
        Long employeeId = n.recipientEmployeeId();

        MessengerRoom room = roomRepository
                .findByTenantIdAndDmKey(tenantId, MessengerRoom.systemKeyOf(employeeId))
                .orElseGet(() -> createRoom(n));

        MessengerMessage saved = messageRepository.saveAndFlush(MessengerMessage.system(
                tenantId, room.getId(), clip(n.senderName(), MAX_NAME_LENGTH, "알림"),
                clip(n.content(), MAX_CONTENT_LENGTH, ""), safeLink(n.linkPath())));
        roomRepository.advanceLastMessage(tenantId, room.getId(), saved.getId(), saved.getCreatedAt());

        events.publishEvent(new MessageCreatedEvent(tenantId, List.of(employeeId), MessageResponse.from(saved)));
    }

    private MessengerRoom createRoom(SystemNotification n) {
        MessengerRoom room = roomRepository.saveAndFlush(MessengerRoom.system(n.tenantId(), n.recipientEmployeeId()));
        memberRepository.save(new MessengerRoomMember(
                n.tenantId(), room.getId(), n.recipientEmployeeId(),
                clip(n.recipientName(), MAX_NAME_LENGTH, UNKNOWN_NAME),
                n.recipientDepartmentName() == null ? null : clip(n.recipientDepartmentName(), MAX_DEPARTMENT_LENGTH, null)));
        return room;
    }

    /** 앱 안 경로(/ 로 시작, // 아님)만 허용한다. DB 체크 제약(chk_messenger_messages_link)과 같은 규칙이다. */
    static String safeLink(String linkPath) {
        if (linkPath == null || linkPath.isBlank()) {
            return null;
        }
        String path = linkPath.strip();
        if (!path.startsWith("/") || path.startsWith("//") || path.length() > MAX_LINK_LENGTH) {
            return null;
        }
        return path;
    }

    private static String clip(String value, int max, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String text = value.strip();
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }
}

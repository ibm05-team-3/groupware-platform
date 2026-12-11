package com.goodlifecoder.groupware.messenger.service;

import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerMessage;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoom;
import com.goodlifecoder.groupware.messenger.domain.enums.RoomType;
import com.goodlifecoder.groupware.messenger.dto.message.MarkReadRequest;
import com.goodlifecoder.groupware.messenger.dto.message.MessagePageResponse;
import com.goodlifecoder.groupware.messenger.dto.message.MessageResponse;
import com.goodlifecoder.groupware.messenger.dto.message.SendMessageRequest;
import com.goodlifecoder.groupware.messenger.event.MessageCreatedEvent;
import com.goodlifecoder.groupware.messenger.event.MessageReadEvent;
import com.goodlifecoder.groupware.messenger.repository.MessengerMessageRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomMemberRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 메시지 전송·조회·읽음 처리.
 * 전송은 WebSocket 이 아니라 REST 로 받는다. 요청마다 JWT 를 검증하고 @PreAuthorize 를 그대로 쓰기 위해서다.
 * 푸시는 커밋 뒤(AFTER_COMMIT)에 이벤트로 나간다.
 */
@Service
@RequiredArgsConstructor
public class MessageService {

    public static final int DEFAULT_PAGE_SIZE = 30;
    public static final int MAX_PAGE_SIZE = 100;

    private final RoomService roomService;
    private final MessengerRoomRepository roomRepository;
    private final MessengerRoomMemberRepository memberRepository;
    private final MessengerMessageRepository messageRepository;
    private final MessengerIdentityResolver identityResolver;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;

    public MessageResponse send(Principal principal, Long roomId, SendMessageRequest request) {
        MessengerIdentity me = identityResolver.resolve(principal);
        String content = request.content().strip();
        if (content.isEmpty()) {
            throw ApiException.badRequest("EMPTY_MESSAGE", "메시지 내용을 입력해 주세요.");
        }

        try {
            return saveMessage(me, roomId, content, request);
        } catch (DataIntegrityViolationException ex) {
            // 같은 clientMsgId 가 동시에 두 번 들어와 uq_messenger_messages_client_msg 에 걸린 경우다.
            // 이 트랜잭션은 이미 롤백됐으므로, 먼저 저장된 메시지를 새로 조회해서 그대로 돌려준다.
            if (request.clientMsgId() != null) {
                var existing = messageRepository.findByTenantIdAndRoomIdAndSenderEmployeeIdAndClientMsgId(
                        me.tenantId(), roomId, me.employeeId(), request.clientMsgId());
                if (existing.isPresent()) {
                    return MessageResponse.from(existing.get());
                }
            }
            throw ex;
        }
    }

    private MessageResponse saveMessage(MessengerIdentity me, Long roomId, String content, SendMessageRequest request) {
        return tx.execute(status -> {
            MessengerRoom room = roomService.requireMemberRoom(me.tenantId(), roomId, me.employeeId());
            if (room.getType() == RoomType.SYSTEM) {
                throw ApiException.forbidden("ROOM_READ_ONLY", "알림방에는 메시지를 보낼 수 없습니다.");
            }

            // 네트워크 재시도로 같은 clientMsgId 가 다시 오면 새로 저장하지 않는다.
            // (동시에 두 번 오는 경우는 uq_messenger_messages_client_msg 가 막고, 그쪽은 클라이언트가 재시도한다.)
            if (request.clientMsgId() != null) {
                var existing = messageRepository.findByTenantIdAndRoomIdAndSenderEmployeeIdAndClientMsgId(
                        me.tenantId(), roomId, me.employeeId(), request.clientMsgId());
                if (existing.isPresent()) {
                    return MessageResponse.from(existing.get());
                }
            }

            MessengerMessage saved = messageRepository.saveAndFlush(MessengerMessage.text(
                    me.tenantId(), roomId, me.employeeId(), me.name(), content, request.clientMsgId()));
            roomRepository.advanceLastMessage(me.tenantId(), roomId, saved.getId(), saved.getCreatedAt());
            // 내가 보낸 메시지는 읽은 것으로 본다.
            memberRepository.advanceLastRead(me.tenantId(), roomId, me.employeeId(), saved.getId());

            MessageResponse response = MessageResponse.from(saved);
            events.publishEvent(new MessageCreatedEvent(
                    me.tenantId(), memberRepository.findEmployeeIdsByRoom(me.tenantId(), roomId), response));
            return response;
        });
    }

    /**
     * 메시지 목록. before / after 는 동시에 줄 수 없다.
     * - 둘 다 없으면 가장 최근 limit 개
     * - before=id : 그 id 보다 오래된 limit 개 (위로 스크롤)
     * - after=id  : 그 id 보다 새로운 limit 개 (재연결 뒤 놓친 것 보충)
     */
    public MessagePageResponse list(Principal principal, Long roomId, Long before, Long after, Integer limit) {
        if (before != null && after != null) {
            throw ApiException.badRequest("INVALID_CURSOR", "before 와 after 는 함께 쓸 수 없습니다.");
        }
        MessengerIdentity me = identityResolver.resolve(principal);
        roomService.requireMemberRoom(me.tenantId(), roomId, me.employeeId());

        int size = limit == null ? DEFAULT_PAGE_SIZE : Math.max(1, Math.min(limit, MAX_PAGE_SIZE));
        PageRequest page = PageRequest.of(0, size + 1); // 한 개 더 읽어서 hasMore 를 판단한다.

        if (after != null) {
            List<MessengerMessage> rows = new ArrayList<>(messageRepository
                    .findByTenantIdAndRoomIdAndIdGreaterThanOrderByIdAsc(me.tenantId(), roomId, after, page));
            boolean hasMore = rows.size() > size;
            return new MessagePageResponse(toResponses(hasMore ? rows.subList(0, size) : rows), hasMore);
        }

        List<MessengerMessage> rows = new ArrayList<>(before == null
                ? messageRepository.findByTenantIdAndRoomIdOrderByIdDesc(me.tenantId(), roomId, page)
                : messageRepository.findByTenantIdAndRoomIdAndIdLessThanOrderByIdDesc(me.tenantId(), roomId, before, page));
        boolean hasMore = rows.size() > size;
        List<MessengerMessage> pageRows = new ArrayList<>(hasMore ? rows.subList(0, size) : rows);
        Collections.reverse(pageRows); // 화면 표시 순서(오래된 것 → 최신)
        return new MessagePageResponse(toResponses(pageRows), hasMore);
    }

    public void markRead(Principal principal, Long roomId, MarkReadRequest request) {
        MessengerIdentity me = identityResolver.resolve(principal);
        MessengerRoom room = roomService.requireMemberRoom(me.tenantId(), roomId, me.employeeId());
        if (room.getLastMessageId() == null) {
            return; // 읽을 메시지가 아직 없다.
        }
        long target = Math.min(request.lastReadMessageId(), room.getLastMessageId());

        tx.executeWithoutResult(status -> {
            int updated = memberRepository.advanceLastRead(me.tenantId(), roomId, me.employeeId(), target);
            if (updated > 0) {
                events.publishEvent(new MessageReadEvent(
                        me.tenantId(), memberRepository.findEmployeeIdsByRoom(me.tenantId(), roomId),
                        roomId, me.employeeId(), target));
            }
        });
    }

    private static List<MessageResponse> toResponses(List<MessengerMessage> rows) {
        return rows.stream().map(MessageResponse::from).toList();
    }
}

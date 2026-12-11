package com.goodlifecoder.groupware.messenger.service;

import com.goodlifecoder.groupware.common.client.hr.EmployeeDirectoryClient;
import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import com.goodlifecoder.groupware.messenger.config.MessengerProperties;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerMessage;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoom;
import com.goodlifecoder.groupware.messenger.dto.message.MarkReadRequest;
import com.goodlifecoder.groupware.messenger.dto.message.MessagePageResponse;
import com.goodlifecoder.groupware.messenger.dto.message.MessageResponse;
import com.goodlifecoder.groupware.messenger.dto.message.SendMessageRequest;
import com.goodlifecoder.groupware.messenger.event.MessageCreatedEvent;
import com.goodlifecoder.groupware.messenger.event.MessageReadEvent;
import com.goodlifecoder.groupware.messenger.repository.MessengerMessageRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomMemberRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MessageServiceTest {

    private static final UUID TENANT_A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID USER = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final long ME = 100L;
    private static final long ROOM_ID = 5L;

    private final RoomService roomService = mock(RoomService.class);
    private final MessengerRoomRepository roomRepository = mock(MessengerRoomRepository.class);
    private final MessengerRoomMemberRepository memberRepository = mock(MessengerRoomMemberRepository.class);
    private final MessengerMessageRepository messageRepository = mock(MessengerMessageRepository.class);
    private final EmployeeDirectoryClient employeeClient = mock(EmployeeDirectoryClient.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private final MessengerProperties properties = new MessengerProperties(null, null, null, null, null, null, null, null);
    private final MessageService service = new MessageService(
            roomService, roomRepository, memberRepository, messageRepository,
            new MessengerIdentityResolver(employeeClient, properties), events, tx);

    private final Principal principal = new Principal(TENANT_A, USER, List.of("messenger:*"), "Bearer t");

    MessageServiceTest() {
        when(employeeClient.getMe(principal)).thenReturn(new EmployeeInfo(ME, "김민서", "영업팀", "사원"));
        when(tx.execute(any())).thenAnswer(inv -> ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null));
        doAnswer(inv -> {
            java.util.function.Consumer<Object> body = inv.getArgument(0);
            body.accept(null);
            return null;
        }).when(tx).executeWithoutResult(any());
    }

    private MessengerRoom groupRoom(Long lastMessageId) {
        MessengerRoom room = MessengerRoom.group(TENANT_A, ME, "팀");
        ReflectionTestUtils.setField(room, "id", ROOM_ID);
        ReflectionTestUtils.setField(room, "lastMessageId", lastMessageId);
        return room;
    }

    private MessengerMessage savedMessage(long id, String content) {
        MessengerMessage m = MessengerMessage.text(TENANT_A, ROOM_ID, ME, "김민서", content, null);
        ReflectionTestUtils.setField(m, "id", id);
        return m;
    }

    @Test
    void 메시지를_보내면_방_멤버_전원에게_푸시_이벤트가_나간다_본문은_앞뒤_공백이_제거된다() {
        when(roomService.requireMemberRoom(TENANT_A, ROOM_ID, ME)).thenReturn(groupRoom(null));
        when(messageRepository.saveAndFlush(any(MessengerMessage.class))).thenAnswer(inv -> {
            MessengerMessage m = inv.getArgument(0);
            ReflectionTestUtils.setField(m, "id", 77L);
            return m;
        });
        when(memberRepository.findEmployeeIdsByRoom(TENANT_A, ROOM_ID)).thenReturn(List.of(ME, 200L, 300L));

        MessageResponse response = service.send(principal, ROOM_ID, new SendMessageRequest("  안녕하세요  ", null));

        assertThat(response.id()).isEqualTo(77L);
        assertThat(response.content()).isEqualTo("안녕하세요");
        assertThat(response.senderEmployeeId()).isEqualTo(ME);
        verify(roomRepository).advanceLastMessage(eq(TENANT_A), eq(ROOM_ID), eq(77L), any());
        verify(memberRepository).advanceLastRead(TENANT_A, ROOM_ID, ME, 77L); // 내가 보낸 건 읽은 것으로 본다

        ArgumentCaptor<MessageCreatedEvent> captor = ArgumentCaptor.forClass(MessageCreatedEvent.class);
        verify(events).publishEvent(captor.capture());
        assertThat(captor.getValue().tenantId()).isEqualTo(TENANT_A);
        assertThat(captor.getValue().recipientEmployeeIds()).containsExactly(ME, 200L, 300L);
    }

    @Test
    void 같은_clientMsgId_재전송은_새로_저장하지_않고_기존_메시지를_돌려준다() {
        UUID clientMsgId = UUID.randomUUID();
        when(roomService.requireMemberRoom(TENANT_A, ROOM_ID, ME)).thenReturn(groupRoom(10L));
        when(messageRepository.findByTenantIdAndRoomIdAndSenderEmployeeIdAndClientMsgId(TENANT_A, ROOM_ID, ME, clientMsgId))
                .thenReturn(java.util.Optional.of(savedMessage(10L, "이미 보냄")));

        MessageResponse response = service.send(principal, ROOM_ID, new SendMessageRequest("이미 보냄", clientMsgId));

        assertThat(response.id()).isEqualTo(10L);
        verify(messageRepository, never()).saveAndFlush(any());
        verify(events, never()).publishEvent(any(MessageCreatedEvent.class));
    }

    @Test
    void 알림방에는_글을_쓸_수_없다() {
        MessengerRoom system = groupRoom(null);
        ReflectionTestUtils.setField(system, "type", com.goodlifecoder.groupware.messenger.domain.enums.RoomType.SYSTEM);
        when(roomService.requireMemberRoom(TENANT_A, ROOM_ID, ME)).thenReturn(system);

        assertThatThrownBy(() -> service.send(principal, ROOM_ID, new SendMessageRequest("hi", null)))
                .isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(ex.getCode()).isEqualTo("ROOM_READ_ONLY");
                });
        verify(messageRepository, never()).saveAndFlush(any());
    }

    @Test
    void 멤버가_아닌_방에는_보낼_수_없다_저장도_이벤트도_없다() {
        when(roomService.requireMemberRoom(TENANT_A, ROOM_ID, ME)).thenThrow(RoomService.roomNotFound());

        assertThatThrownBy(() -> service.send(principal, ROOM_ID, new SendMessageRequest("hi", null)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(messageRepository, never()).saveAndFlush(any());
        verify(events, never()).publishEvent(any(MessageCreatedEvent.class));
    }

    @Test
    void 공백만_있는_메시지는_400() {
        assertThatThrownBy(() -> service.send(principal, ROOM_ID, new SendMessageRequest("   ", null)))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getCode()).isEqualTo("EMPTY_MESSAGE"));
    }

    @Test
    void before_와_after_는_함께_쓸_수_없다() {
        assertThatThrownBy(() -> service.list(principal, ROOM_ID, 5L, 3L, null))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getCode()).isEqualTo("INVALID_CURSOR"));
    }

    @Test
    void 이전_메시지_조회는_한_개_더_읽어_hasMore를_판단하고_오름차순으로_돌려준다() {
        when(roomService.requireMemberRoom(TENANT_A, ROOM_ID, ME)).thenReturn(groupRoom(30L));
        // limit=2 → 3개를 요청. DB 는 id 내림차순으로 돌려준다.
        when(messageRepository.findByTenantIdAndRoomIdAndIdLessThanOrderByIdDesc(
                eq(TENANT_A), eq(ROOM_ID), eq(30L), any(Pageable.class)))
                .thenReturn(List.of(savedMessage(29L, "c"), savedMessage(28L, "b"), savedMessage(27L, "a")));

        MessagePageResponse page = service.list(principal, ROOM_ID, 30L, null, 2);

        assertThat(page.hasMore()).isTrue();
        assertThat(page.messages()).extracting(MessageResponse::id).containsExactly(28L, 29L);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(messageRepository).findByTenantIdAndRoomIdAndIdLessThanOrderByIdDesc(
                eq(TENANT_A), eq(ROOM_ID), eq(30L), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(3);
    }

    @Test
    void 조회는_항상_토큰의_테넌트로_걸린다() {
        when(roomService.requireMemberRoom(TENANT_A, ROOM_ID, ME)).thenReturn(groupRoom(null));

        service.list(principal, ROOM_ID, null, null, null);

        verify(messageRepository).findByTenantIdAndRoomIdOrderByIdDesc(eq(TENANT_A), eq(ROOM_ID), any(Pageable.class));
        verify(messageRepository, never()).findByTenantIdAndRoomIdOrderByIdDesc(eq(TENANT_B), anyLong(), any());
    }

    @Test
    void 읽음_위치는_방의_마지막_메시지를_넘지_못한다() {
        when(roomService.requireMemberRoom(TENANT_A, ROOM_ID, ME)).thenReturn(groupRoom(50L));
        when(memberRepository.advanceLastRead(TENANT_A, ROOM_ID, ME, 50L)).thenReturn(1);
        when(memberRepository.findEmployeeIdsByRoom(TENANT_A, ROOM_ID)).thenReturn(List.of(ME, 200L));

        service.markRead(principal, ROOM_ID, new MarkReadRequest(9999L));

        verify(memberRepository).advanceLastRead(TENANT_A, ROOM_ID, ME, 50L);
        ArgumentCaptor<MessageReadEvent> captor = ArgumentCaptor.forClass(MessageReadEvent.class);
        verify(events).publishEvent(captor.capture());
        assertThat(captor.getValue().lastReadMessageId()).isEqualTo(50L);
        assertThat(captor.getValue().employeeId()).isEqualTo(ME);
    }

    @Test
    void 이미_읽은_위치면_읽음_이벤트를_다시_보내지_않는다() {
        when(roomService.requireMemberRoom(TENANT_A, ROOM_ID, ME)).thenReturn(groupRoom(50L));
        when(memberRepository.advanceLastRead(TENANT_A, ROOM_ID, ME, 40L)).thenReturn(0);

        service.markRead(principal, ROOM_ID, new MarkReadRequest(40L));

        verify(events, never()).publishEvent(any(MessageReadEvent.class));
    }
}

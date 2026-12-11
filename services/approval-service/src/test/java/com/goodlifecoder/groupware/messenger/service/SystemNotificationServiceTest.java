package com.goodlifecoder.groupware.messenger.service;

import com.goodlifecoder.groupware.messenger.domain.entity.MessengerMessage;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoom;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoomMember;
import com.goodlifecoder.groupware.messenger.domain.enums.MessageType;
import com.goodlifecoder.groupware.messenger.domain.enums.RoomType;
import com.goodlifecoder.groupware.messenger.event.MessageCreatedEvent;
import com.goodlifecoder.groupware.messenger.repository.MessengerMessageRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomMemberRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SystemNotificationServiceTest {

    private static final UUID TENANT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final long EMPLOYEE = 101L;
    private static final long ROOM_ID = 7L;
    private static final String DM_KEY = "sys:101";

    private final MessengerRoomRepository roomRepository = mock(MessengerRoomRepository.class);
    private final MessengerRoomMemberRepository memberRepository = mock(MessengerRoomMemberRepository.class);
    private final MessengerMessageRepository messageRepository = mock(MessengerMessageRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final SystemNotificationService service = new SystemNotificationService(
            roomRepository, memberRepository, messageRepository, events, txManager);

    SystemNotificationServiceTest() {
        when(roomRepository.saveAndFlush(any(MessengerRoom.class))).thenAnswer(inv -> {
            MessengerRoom room = inv.getArgument(0);
            ReflectionTestUtils.setField(room, "id", ROOM_ID);
            return room;
        });
        when(messageRepository.saveAndFlush(any(MessengerMessage.class))).thenAnswer(inv -> {
            MessengerMessage message = inv.getArgument(0);
            ReflectionTestUtils.setField(message, "id", 55L);
            return message;
        });
    }

    private static SystemNotification notification(String content, String linkPath) {
        return new SystemNotification(TENANT, EMPLOYEE, "이수진", "영업팀", "결재", content, linkPath);
    }

    private static MessengerRoom existingRoom() {
        MessengerRoom room = MessengerRoom.system(TENANT, EMPLOYEE);
        ReflectionTestUtils.setField(room, "id", ROOM_ID);
        return room;
    }

    @Test
    void 알림방이_없으면_만들고_멤버와_메시지를_저장한_뒤_받는_사람에게만_푸시한다() {
        when(roomRepository.findByTenantIdAndDmKey(TENANT, DM_KEY)).thenReturn(Optional.empty());

        service.deliver(notification("결재 요청이 도착했습니다.", "/approvals/documents/100"));

        ArgumentCaptor<MessengerRoom> room = ArgumentCaptor.forClass(MessengerRoom.class);
        verify(roomRepository).saveAndFlush(room.capture());
        assertThat(room.getValue().getType()).isEqualTo(RoomType.SYSTEM);
        assertThat(room.getValue().getDmKey()).isEqualTo(DM_KEY);
        assertThat(room.getValue().getName()).isNull();
        assertThat(room.getValue().getCreatedByEmployeeId()).isNull();

        ArgumentCaptor<MessengerRoomMember> member = ArgumentCaptor.forClass(MessengerRoomMember.class);
        verify(memberRepository).save(member.capture());
        assertThat(member.getValue().getTenantId()).isEqualTo(TENANT);
        assertThat(member.getValue().getRoomId()).isEqualTo(ROOM_ID);
        assertThat(member.getValue().getEmployeeId()).isEqualTo(EMPLOYEE);
        assertThat(member.getValue().getEmployeeName()).isEqualTo("이수진");
        assertThat(member.getValue().getDepartmentName()).isEqualTo("영업팀");

        ArgumentCaptor<MessengerMessage> message = ArgumentCaptor.forClass(MessengerMessage.class);
        verify(messageRepository).saveAndFlush(message.capture());
        assertThat(message.getValue().getType()).isEqualTo(MessageType.SYSTEM);
        assertThat(message.getValue().getSenderEmployeeId()).isNull(); // chk_messenger_messages_sender
        assertThat(message.getValue().getSenderName()).isEqualTo("결재");
        assertThat(message.getValue().getRoomId()).isEqualTo(ROOM_ID);
        assertThat(message.getValue().getContent()).isEqualTo("결재 요청이 도착했습니다.");
        assertThat(message.getValue().getLinkPath()).isEqualTo("/approvals/documents/100");

        verify(roomRepository).advanceLastMessage(eq(TENANT), eq(ROOM_ID), eq(55L), any());

        ArgumentCaptor<MessageCreatedEvent> event = ArgumentCaptor.forClass(MessageCreatedEvent.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue().tenantId()).isEqualTo(TENANT);
        assertThat(event.getValue().recipientEmployeeIds()).containsExactly(EMPLOYEE);
        assertThat(event.getValue().message().linkPath()).isEqualTo("/approvals/documents/100");
    }

    @Test
    void 알림방이_이미_있으면_새로_만들지_않고_메시지만_넣는다() {
        when(roomRepository.findByTenantIdAndDmKey(TENANT, DM_KEY)).thenReturn(Optional.of(existingRoom()));

        service.deliver(notification("결재가 반려되었습니다.", null));

        verify(roomRepository, never()).saveAndFlush(any(MessengerRoom.class));
        verify(memberRepository, never()).save(any(MessengerRoomMember.class));
        verify(messageRepository).saveAndFlush(any(MessengerMessage.class));
        verify(roomRepository).advanceLastMessage(eq(TENANT), eq(ROOM_ID), eq(55L), any());
    }

    @Test
    void 알림방이_동시에_만들어져_충돌하면_한_번_다시_시도해_기존_방에_넣는다() {
        when(roomRepository.findByTenantIdAndDmKey(TENANT, DM_KEY))
                .thenReturn(Optional.empty())          // 첫 시도: 아직 없어서 만들려다 uq_messenger_rooms_tenant_dm 에 걸린다
                .thenReturn(Optional.of(existingRoom())); // 재시도: 다른 쪽이 만든 방이 보인다
        // when(...) 으로 다시 걸면 생성자에서 건 Answer 가 null 인자로 실행되므로 doThrow 로 건다.
        doThrow(new DataIntegrityViolationException("duplicate dm_key"))
                .when(roomRepository).saveAndFlush(any(MessengerRoom.class));

        service.deliver(notification("결재 요청이 도착했습니다.", null));

        verify(roomRepository, times(2)).findByTenantIdAndDmKey(TENANT, DM_KEY);
        verify(messageRepository, times(1)).saveAndFlush(any(MessengerMessage.class));
        verify(events, times(1)).publishEvent(any(MessageCreatedEvent.class));
    }

    @Test
    void 본문이_길면_자르고_앱_밖으로_나가는_링크는_버린다() {
        when(roomRepository.findByTenantIdAndDmKey(TENANT, DM_KEY)).thenReturn(Optional.of(existingRoom()));

        service.deliver(notification("가".repeat(5000), "//evil.example/phish"));

        ArgumentCaptor<MessengerMessage> message = ArgumentCaptor.forClass(MessengerMessage.class);
        verify(messageRepository).saveAndFlush(message.capture());
        assertThat(message.getValue().getContent()).hasSize(SystemNotificationService.MAX_CONTENT_LENGTH);
        assertThat(message.getValue().getLinkPath()).isNull();
    }

    @Test
    void 링크는_슬래시로_시작하는_앱_안_경로만_허용한다() {
        assertThat(SystemNotificationService.safeLink("/approvals/documents/1")).isEqualTo("/approvals/documents/1");
        assertThat(SystemNotificationService.safeLink("  /messenger/3  ")).isEqualTo("/messenger/3");
        assertThat(SystemNotificationService.safeLink("https://evil.example")).isNull();
        assertThat(SystemNotificationService.safeLink("//evil.example")).isNull();
        assertThat(SystemNotificationService.safeLink("javascript:alert(1)")).isNull();
        assertThat(SystemNotificationService.safeLink("  ")).isNull();
        assertThat(SystemNotificationService.safeLink(null)).isNull();
        assertThat(SystemNotificationService.safeLink("/" + "a".repeat(200))).isNull(); // 201자: 컬럼(200) 초과
    }
}

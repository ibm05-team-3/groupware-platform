package com.goodlifecoder.groupware.messenger.service;

import com.goodlifecoder.groupware.common.client.hr.EmployeeDirectoryClient;
import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import com.goodlifecoder.groupware.messenger.config.MessengerProperties;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerMessage;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoom;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoomMember;
import com.goodlifecoder.groupware.messenger.domain.enums.MessageType;
import com.goodlifecoder.groupware.messenger.domain.enums.RoomType;
import com.goodlifecoder.groupware.messenger.dto.room.InviteMembersRequest;
import com.goodlifecoder.groupware.messenger.dto.room.RoomResponse;
import com.goodlifecoder.groupware.messenger.event.MessageCreatedEvent;
import com.goodlifecoder.groupware.messenger.event.RoomCreatedEvent;
import com.goodlifecoder.groupware.messenger.event.RoomLeftEvent;
import com.goodlifecoder.groupware.messenger.event.RoomUpdatedEvent;
import com.goodlifecoder.groupware.messenger.repository.MessengerMessageRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomMemberRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoomMemberServiceTest {

    private static final UUID TENANT_A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID USER = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final long ME = 100L;
    private static final long ROOM_ID = 5L;
    private static final long NOTICE_ID = 900L;

    private final RoomService roomService = mock(RoomService.class);
    private final MessengerRoomRepository roomRepository = mock(MessengerRoomRepository.class);
    private final MessengerRoomMemberRepository memberRepository = mock(MessengerRoomMemberRepository.class);
    private final MessengerMessageRepository messageRepository = mock(MessengerMessageRepository.class);
    private final EmployeeDirectoryClient employeeClient = mock(EmployeeDirectoryClient.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    // 그룹방 최대 인원 4명 (본인 포함)
    private final MessengerProperties properties = new MessengerProperties(null, 4, null, null, null, null, null, null);
    private final RoomMemberService service = new RoomMemberService(
            roomService, roomRepository, memberRepository, messageRepository,
            new MessengerIdentityResolver(employeeClient, properties), properties, events, tx);

    private final Principal principal = new Principal(TENANT_A, USER, List.of("hr:getMyEmployee"), "Bearer t");

    RoomMemberServiceTest() {
        when(employeeClient.getMe(principal)).thenReturn(new EmployeeInfo(ME, "김민서", "영업팀", "사원"));
        doAnswer(inv -> {
            Consumer<Object> body = inv.getArgument(0);
            body.accept(null);
            return null;
        }).when(tx).executeWithoutResult(any());
        // 안내 메시지는 저장될 때 id 가 붙는다.
        when(messageRepository.saveAndFlush(any(MessengerMessage.class))).thenAnswer(inv -> {
            MessengerMessage saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", NOTICE_ID);
            return saved;
        });
    }

    private MessengerRoom groupRoom(Long lastMessageId) {
        MessengerRoom room = MessengerRoom.group(TENANT_A, ME, "프로젝트");
        ReflectionTestUtils.setField(room, "id", ROOM_ID);
        ReflectionTestUtils.setField(room, "lastMessageId", lastMessageId);
        return room;
    }

    private MessengerRoom directRoom() {
        MessengerRoom room = MessengerRoom.direct(TENANT_A, ME, 200L);
        ReflectionTestUtils.setField(room, "id", ROOM_ID);
        return room;
    }

    /** 방 안에 이 직원들이 있고, 내가 그 방의 멤버인 상태로 만든다. */
    private void roomHas(MessengerRoom room, Long... employeeIds) {
        when(roomService.requireMemberRoom(TENANT_A, ROOM_ID, ME)).thenReturn(room);
        when(roomRepository.findByTenantIdAndIdForUpdate(TENANT_A, ROOM_ID)).thenReturn(Optional.of(room));
        when(memberRepository.existsByTenantIdAndRoomIdAndEmployeeId(TENANT_A, ROOM_ID, ME)).thenReturn(true);
        when(memberRepository.findEmployeeIdsByRoom(TENANT_A, ROOM_ID)).thenReturn(List.of(employeeIds));
    }

    private static EmployeeInfo employee(long id, String name) {
        return new EmployeeInfo(id, name, "인사팀", "사원");
    }

    private static InviteMembersRequest invite(Long... ids) {
        return new InviteMembersRequest(List.of(ids));
    }

    private static void assertApi(Throwable thrown, HttpStatus status, String code) {
        assertThat(thrown).isInstanceOfSatisfying(ApiException.class, ex -> {
            assertThat(ex.getStatus()).isEqualTo(status);
            assertThat(ex.getCode()).isEqualTo(code);
        });
    }

    // ---- 초대 ----

    @Test
    void 초대하면_새_멤버를_넣고_안내_메시지와_이벤트_세_가지를_보낸다() {
        roomHas(groupRoom(40L), ME, 200L);
        when(roomService.lookupInvitable(any(), anyCollection()))
                .thenReturn(Map.of(300L, employee(300L, "박준호"), 400L, employee(400L, "최유리")));
        RoomResponse response = new RoomResponse(ROOM_ID, RoomType.GROUP, "프로젝트", List.of(), null, 0L, null, null);
        when(roomService.getRoom(principal, ROOM_ID)).thenReturn(response);

        // 본인(100), 이미 있는 직원(200), 중복(300)이 섞여 있어도 새 직원 둘만 들어간다.
        RoomResponse result = service.invite(principal, ROOM_ID, invite(300L, 200L, 100L, 400L, 300L));

        assertThat(result).isSameAs(response);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<MessengerRoomMember>> members = ArgumentCaptor.forClass((Class) Iterable.class);
        verify(memberRepository).saveAllAndFlush(members.capture());
        assertThat(members.getValue()).extracting(MessengerRoomMember::getEmployeeId).containsExactly(300L, 400L);
        // 초대 전 메시지(40번까지)는 읽은 것으로 시작한다.
        assertThat(members.getValue()).allSatisfy(m -> assertThat(m.getLastReadMessageId()).isEqualTo(40L));

        ArgumentCaptor<MessengerMessage> notice = ArgumentCaptor.forClass(MessengerMessage.class);
        verify(messageRepository).saveAndFlush(notice.capture());
        assertThat(notice.getValue().getType()).isEqualTo(MessageType.SYSTEM);
        assertThat(notice.getValue().getSenderEmployeeId()).isNull();
        assertThat(notice.getValue().getContent()).isEqualTo("김민서님이 박준호님, 최유리님을 초대했습니다.");
        verify(roomRepository).advanceLastMessage(any(), any(), any(), any());

        ArgumentCaptor<Object> published = ArgumentCaptor.forClass(Object.class);
        verify(events, times(3)).publishEvent(published.capture());
        assertThat(published.getAllValues().get(0)).isInstanceOfSatisfying(RoomCreatedEvent.class,
                e -> assertThat(e.recipientEmployeeIds()).containsExactly(300L, 400L));
        assertThat(published.getAllValues().get(1)).isInstanceOfSatisfying(RoomUpdatedEvent.class,
                e -> assertThat(e.recipientEmployeeIds()).containsExactly(ME, 200L));
        assertThat(published.getAllValues().get(2)).isInstanceOfSatisfying(MessageCreatedEvent.class,
                e -> assertThat(e.recipientEmployeeIds()).containsExactly(ME, 200L, 300L, 400L));
    }

    @Test
    void 방에_아직_메시지가_없으면_새_멤버의_읽음_위치는_0이다() {
        roomHas(groupRoom(null), ME);
        when(roomService.lookupInvitable(any(), anyCollection())).thenReturn(Map.of(300L, employee(300L, "박준호")));

        service.invite(principal, ROOM_ID, invite(300L));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<MessengerRoomMember>> members = ArgumentCaptor.forClass((Class) Iterable.class);
        verify(memberRepository).saveAllAndFlush(members.capture());
        assertThat(members.getValue()).allSatisfy(m -> assertThat(m.getLastReadMessageId()).isZero());
    }

    @Test
    void 본인만_고르면_400() {
        assertThatThrownBy(() -> service.invite(principal, ROOM_ID, invite(100L)))
                .satisfies(ex -> assertApi(ex, HttpStatus.BAD_REQUEST, "INVALID_MEMBER_COUNT"));
        verify(memberRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void 모두_이미_방에_있으면_409이고_hr를_부르지_않는다() {
        roomHas(groupRoom(null), ME, 200L);

        assertThatThrownBy(() -> service.invite(principal, ROOM_ID, invite(200L)))
                .satisfies(ex -> assertApi(ex, HttpStatus.CONFLICT, "ALREADY_MEMBER"));
        verify(roomService, never()).lookupInvitable(any(), anyCollection());
        verify(memberRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void 일대일_방에는_초대할_수_없다() {
        roomHas(directRoom(), ME, 200L);

        assertThatThrownBy(() -> service.invite(principal, ROOM_ID, invite(300L)))
                .satisfies(ex -> assertApi(ex, HttpStatus.BAD_REQUEST, "NOT_GROUP_ROOM"));
        verify(roomService, never()).lookupInvitable(any(), anyCollection());
    }

    @Test
    void 방_멤버가_아니면_404() {
        when(roomService.requireMemberRoom(TENANT_A, ROOM_ID, ME)).thenThrow(RoomService.roomNotFound());

        assertThatThrownBy(() -> service.invite(principal, ROOM_ID, invite(300L)))
                .satisfies(ex -> assertApi(ex, HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND"));
        verify(memberRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void 최대_인원을_넘으면_400이고_아무것도_저장하지_않는다() {
        // 최대 4명인데 지금 3명이고 2명을 더 부르면 5명이다.
        roomHas(groupRoom(null), ME, 200L, 201L);
        when(roomService.lookupInvitable(any(), anyCollection()))
                .thenReturn(Map.of(300L, employee(300L, "박준호"), 400L, employee(400L, "최유리")));

        assertThatThrownBy(() -> service.invite(principal, ROOM_ID, invite(300L, 400L)))
                .satisfies(ex -> assertApi(ex, HttpStatus.BAD_REQUEST, "TOO_MANY_MEMBERS"));
        verify(memberRepository, never()).saveAllAndFlush(any());
        verify(messageRepository, never()).saveAndFlush(any());
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void 잠금_뒤에_이미_다른_사람이_초대했으면_409() {
        // 사전 확인 때는 없었는데, 트랜잭션 안에서 다시 읽으면 300 이 벌써 들어와 있는 경우
        MessengerRoom room = groupRoom(null);
        when(roomService.requireMemberRoom(TENANT_A, ROOM_ID, ME)).thenReturn(room);
        when(roomRepository.findByTenantIdAndIdForUpdate(TENANT_A, ROOM_ID)).thenReturn(Optional.of(room));
        when(memberRepository.existsByTenantIdAndRoomIdAndEmployeeId(TENANT_A, ROOM_ID, ME)).thenReturn(true);
        when(memberRepository.findEmployeeIdsByRoom(TENANT_A, ROOM_ID))
                .thenReturn(List.of(ME))
                .thenReturn(List.of(ME, 300L));
        when(roomService.lookupInvitable(any(), anyCollection())).thenReturn(Map.of(300L, employee(300L, "박준호")));

        assertThatThrownBy(() -> service.invite(principal, ROOM_ID, invite(300L)))
                .satisfies(ex -> assertApi(ex, HttpStatus.CONFLICT, "ALREADY_MEMBER"));
        verify(memberRepository, never()).saveAllAndFlush(any());
    }

    // ---- 나가기 ----

    @Test
    void 나가면_멤버를_지우고_남은_사람에게_안내하고_내_다른_탭에는_room_left를_보낸다() {
        MessengerRoom room = groupRoom(10L);
        roomHas(room, ME, 200L);
        when(memberRepository.findByTenantIdAndRoomIdAndEmployeeId(TENANT_A, ROOM_ID, ME))
                .thenReturn(Optional.of(new MessengerRoomMember(TENANT_A, ROOM_ID, ME, "김민서", "영업팀")));
        // 지운 뒤에는 200 만 남는다.
        when(memberRepository.findEmployeeIdsByRoom(TENANT_A, ROOM_ID)).thenReturn(List.of(200L));

        service.leave(principal, ROOM_ID);

        verify(memberRepository).removeMember(TENANT_A, ROOM_ID, ME);
        ArgumentCaptor<MessengerMessage> notice = ArgumentCaptor.forClass(MessengerMessage.class);
        verify(messageRepository).saveAndFlush(notice.capture());
        assertThat(notice.getValue().getContent()).isEqualTo("김민서님이 나갔습니다.");

        ArgumentCaptor<Object> published = ArgumentCaptor.forClass(Object.class);
        verify(events, times(3)).publishEvent(published.capture());
        assertThat(published.getAllValues().get(0)).isInstanceOfSatisfying(RoomUpdatedEvent.class,
                e -> assertThat(e.recipientEmployeeIds()).containsExactly(200L));
        assertThat(published.getAllValues().get(1)).isInstanceOfSatisfying(MessageCreatedEvent.class,
                e -> assertThat(e.recipientEmployeeIds()).containsExactly(200L));
        assertThat(published.getAllValues().get(2)).isInstanceOfSatisfying(RoomLeftEvent.class, e -> {
            assertThat(e.employeeId()).isEqualTo(ME);
            assertThat(e.roomId()).isEqualTo(ROOM_ID);
        });
    }

    @Test
    void 마지막_사람이_나가면_안내_메시지_없이_room_left만_보낸다() {
        roomHas(groupRoom(null), ME);
        when(memberRepository.findByTenantIdAndRoomIdAndEmployeeId(TENANT_A, ROOM_ID, ME))
                .thenReturn(Optional.of(new MessengerRoomMember(TENANT_A, ROOM_ID, ME, "김민서", "영업팀")));
        when(memberRepository.findEmployeeIdsByRoom(TENANT_A, ROOM_ID)).thenReturn(List.of());

        service.leave(principal, ROOM_ID);

        verify(memberRepository).removeMember(TENANT_A, ROOM_ID, ME);
        verify(messageRepository, never()).saveAndFlush(any());
        verify(roomRepository, never()).advanceLastMessage(any(), anyLong(), anyLong(), any(Instant.class));
        ArgumentCaptor<Object> published = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(published.capture());
        assertThat(published.getValue()).isInstanceOf(RoomLeftEvent.class);
    }

    @Test
    void 일대일_방은_나갈_수_없다() {
        roomHas(directRoom(), ME, 200L);

        assertThatThrownBy(() -> service.leave(principal, ROOM_ID))
                .satisfies(ex -> assertApi(ex, HttpStatus.BAD_REQUEST, "NOT_GROUP_ROOM"));
        verify(memberRepository, never()).removeMember(any(), anyLong(), anyLong());
    }

    @Test
    void 멤버가_아니면_나가기도_404() {
        MessengerRoom room = groupRoom(null);
        when(roomRepository.findByTenantIdAndIdForUpdate(TENANT_A, ROOM_ID)).thenReturn(Optional.of(room));
        when(memberRepository.existsByTenantIdAndRoomIdAndEmployeeId(TENANT_A, ROOM_ID, ME)).thenReturn(false);

        assertThatThrownBy(() -> service.leave(principal, ROOM_ID))
                .satisfies(ex -> assertApi(ex, HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND"));
        verify(memberRepository, never()).removeMember(any(), anyLong(), anyLong());
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void 없는_방_나가기는_404() {
        when(roomRepository.findByTenantIdAndIdForUpdate(TENANT_A, ROOM_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.leave(principal, ROOM_ID))
                .satisfies(ex -> assertApi(ex, HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND"));
    }

    // ---- 안내 문구 ----

    @Test
    void 초대_안내는_세_명까지_이름을_다_보여_주고_넘으면_줄인다() {
        assertThat(RoomMemberService.inviteNotice("김민서", List.of("이수진")))
                .isEqualTo("김민서님이 이수진님을 초대했습니다.");
        assertThat(RoomMemberService.inviteNotice("김민서", List.of("이수진", "박준호", "최유리")))
                .isEqualTo("김민서님이 이수진님, 박준호님, 최유리님을 초대했습니다.");
        assertThat(RoomMemberService.inviteNotice("김민서", List.of("이수진", "박준호", "최유리", "정하늘", "한지우")))
                .isEqualTo("김민서님이 이수진님 외 4명을 초대했습니다.");
    }

    @Test
    void 나가기_안내_문구() {
        assertThat(RoomMemberService.leaveNotice("김민서")).isEqualTo("김민서님이 나갔습니다.");
    }
}

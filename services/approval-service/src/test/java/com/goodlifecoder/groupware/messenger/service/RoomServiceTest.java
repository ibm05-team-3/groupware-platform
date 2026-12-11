package com.goodlifecoder.groupware.messenger.service;

import com.goodlifecoder.groupware.common.client.hr.EmployeeDirectoryClient;
import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import com.goodlifecoder.groupware.messenger.config.MessengerProperties;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoom;
import com.goodlifecoder.groupware.messenger.domain.enums.RoomType;
import com.goodlifecoder.groupware.messenger.dto.room.CreateRoomRequest;
import com.goodlifecoder.groupware.messenger.event.RoomCreatedEvent;
import com.goodlifecoder.groupware.messenger.repository.MessengerMessageRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomMemberRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoomServiceTest {

    private static final UUID TENANT_A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID USER = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final long ME = 100L;

    private final MessengerRoomRepository roomRepository = mock(MessengerRoomRepository.class);
    private final MessengerRoomMemberRepository memberRepository = mock(MessengerRoomMemberRepository.class);
    private final MessengerMessageRepository messageRepository = mock(MessengerMessageRepository.class);
    private final EmployeeDirectoryClient employeeClient = mock(EmployeeDirectoryClient.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private final MessengerProperties properties = new MessengerProperties(null, 3, null, null, null, null, null, null);
    private final RoomService service = new RoomService(
            roomRepository, memberRepository, messageRepository, employeeClient,
            new MessengerIdentityResolver(employeeClient, properties), properties, events, tx);

    private final Principal principal = new Principal(TENANT_A, USER, List.of("messenger:*"), "Bearer t");

    RoomServiceTest() {
        when(employeeClient.getMe(principal)).thenReturn(new EmployeeInfo(ME, "김민서", "영업팀", "사원"));
        when(tx.execute(any())).thenAnswer(inv -> ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null));
    }

    @Test
    void 일대일_방_키는_두_사람_순서와_상관없이_같다() {
        assertThat(MessengerRoom.dmKeyOf(5, 3)).isEqualTo("3:5").isEqualTo(MessengerRoom.dmKeyOf(3, 5));
    }

    @Test
    void 다른_회사의_방은_없는_방과_같은_404로_답한다() {
        when(roomRepository.findByTenantIdAndId(TENANT_B, 1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.requireMemberRoom(TENANT_B, 1L, ME))
                .isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getCode()).isEqualTo("ROOM_NOT_FOUND");
                });
    }

    @Test
    void 멤버가_아닌_방은_404이고_존재_여부를_드러내지_않는다() {
        MessengerRoom room = MessengerRoom.group(TENANT_A, 1L, "x");
        when(roomRepository.findByTenantIdAndId(TENANT_A, 7L)).thenReturn(Optional.of(room));
        when(memberRepository.existsByTenantIdAndRoomIdAndEmployeeId(TENANT_A, 7L, ME)).thenReturn(false);

        assertThatThrownBy(() -> service.requireMemberRoom(TENANT_A, 7L, ME))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void 일대일_방이_이미_있으면_새로_만들지_않고_기존_방을_돌려준다() {
        when(employeeClient.getByIds(eq(principal), anyCollection()))
                .thenReturn(Map.of(200L, new EmployeeInfo(200L, "이수진", "인사팀", "팀장")));
        MessengerRoom existing = MessengerRoom.direct(TENANT_A, ME, 200L);
        ReflectionTestUtils.setField(existing, "id", 9L);
        when(roomRepository.findByTenantIdAndDmKey(TENANT_A, "100:200")).thenReturn(Optional.of(existing));
        when(roomRepository.findByTenantIdAndId(TENANT_A, 9L)).thenReturn(Optional.of(existing));
        when(memberRepository.existsByTenantIdAndRoomIdAndEmployeeId(TENANT_A, 9L, ME)).thenReturn(true);

        RoomService.CreateResult result = service.createRoom(principal,
                new CreateRoomRequest(RoomType.DIRECT, null, List.of(200L)));

        assertThat(result.created()).isFalse();
        assertThat(result.room().id()).isEqualTo(9L);
        verify(roomRepository, never()).saveAndFlush(any());
        verify(events, never()).publishEvent(any(RoomCreatedEvent.class));
    }

    @Test
    void 그룹방을_만들면_다른_멤버에게만_room_new_이벤트를_보낸다() {
        when(employeeClient.getByIds(eq(principal), anyCollection())).thenReturn(Map.of(
                200L, new EmployeeInfo(200L, "이수진", "인사팀", "팀장"),
                300L, new EmployeeInfo(300L, "박준호", "영업팀", "부서장")));
        when(roomRepository.saveAndFlush(any(MessengerRoom.class))).thenAnswer(inv -> {
            MessengerRoom room = inv.getArgument(0);
            ReflectionTestUtils.setField(room, "id", 11L);
            return room;
        });
        MessengerRoom saved = MessengerRoom.group(TENANT_A, ME, "프로젝트");
        ReflectionTestUtils.setField(saved, "id", 11L);
        when(roomRepository.findByTenantIdAndId(TENANT_A, 11L)).thenReturn(Optional.of(saved));
        when(memberRepository.existsByTenantIdAndRoomIdAndEmployeeId(TENANT_A, 11L, ME)).thenReturn(true);

        // 본인(100)이 목록에 섞여 있어도 제외되고, 중복도 합쳐진다.
        RoomService.CreateResult result = service.createRoom(principal,
                new CreateRoomRequest(RoomType.GROUP, " 프로젝트 ", List.of(200L, 300L, 100L, 200L)));

        assertThat(result.created()).isTrue();
        ArgumentCaptor<RoomCreatedEvent> captor = ArgumentCaptor.forClass(RoomCreatedEvent.class);
        verify(events).publishEvent(captor.capture());
        assertThat(captor.getValue().tenantId()).isEqualTo(TENANT_A);
        assertThat(captor.getValue().recipientEmployeeIds()).containsExactlyInAnyOrder(200L, 300L);
    }

    @Test
    void 그룹방_이름이_없으면_400() {
        assertThatThrownBy(() -> service.createRoom(principal,
                new CreateRoomRequest(RoomType.GROUP, "  ", List.of(200L))))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getCode()).isEqualTo("ROOM_NAME_REQUIRED"));
    }

    @Test
    void 그룹방_최대_인원을_넘으면_400() {
        // maxGroupMembers=3 이므로 본인 포함 4명은 불가
        assertThatThrownBy(() -> service.createRoom(principal,
                new CreateRoomRequest(RoomType.GROUP, "팀", List.of(200L, 300L, 400L))))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getCode()).isEqualTo("TOO_MANY_MEMBERS"));
    }

    @Test
    void 일대일은_상대가_정확히_한_명이어야_한다() {
        assertThatThrownBy(() -> service.createRoom(principal,
                new CreateRoomRequest(RoomType.DIRECT, null, List.of(100L))))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getCode()).isEqualTo("INVALID_MEMBER_COUNT"));
    }

    @Test
    void 없거나_다른_회사_직원이_섞이면_400() {
        // hr 는 없는 id, 타 회사 id 를 결과에서 뺀다.
        when(employeeClient.getByIds(eq(principal), anyCollection()))
                .thenReturn(Map.of(200L, new EmployeeInfo(200L, "이수진", "인사팀", "팀장")));

        assertThatThrownBy(() -> service.createRoom(principal,
                new CreateRoomRequest(RoomType.GROUP, "팀", List.of(200L, 999L))))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getCode()).isEqualTo("INVALID_MEMBER"));
        verify(roomRepository, never()).saveAndFlush(any());
    }

    @Test
    void SYSTEM_방은_만들_수_없다() {
        assertThatThrownBy(() -> service.createRoom(principal,
                new CreateRoomRequest(RoomType.SYSTEM, null, List.of(200L))))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getCode()).isEqualTo("INVALID_ROOM_TYPE"));
    }
}

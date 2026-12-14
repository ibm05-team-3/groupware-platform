package com.goodlifecoder.groupware.messenger.service;

import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import com.goodlifecoder.groupware.messenger.config.MessengerProperties;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerMessage;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoom;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoomMember;
import com.goodlifecoder.groupware.messenger.domain.enums.RoomType;
import com.goodlifecoder.groupware.messenger.dto.message.MessageResponse;
import com.goodlifecoder.groupware.messenger.dto.room.InviteMembersRequest;
import com.goodlifecoder.groupware.messenger.dto.room.RoomResponse;
import com.goodlifecoder.groupware.messenger.event.MessageCreatedEvent;
import com.goodlifecoder.groupware.messenger.event.RoomCreatedEvent;
import com.goodlifecoder.groupware.messenger.event.RoomLeftEvent;
import com.goodlifecoder.groupware.messenger.event.RoomUpdatedEvent;
import com.goodlifecoder.groupware.messenger.repository.MessengerMessageRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomMemberRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 그룹 대화방 멤버 관리 (초대, 나가기).
 *
 * - 그룹방에서만 한다. 1:1 방과 알림방은 멤버가 바뀌지 않는다.
 * - 초대는 방 멤버 누구나 할 수 있다. 나가기는 본인만 한다. (내보내기는 없다)
 * - 멤버 변경은 방 행을 잠근 트랜잭션 안에서 한다. 같은 방의 초대·나가기가 겹쳐도 최대 인원이 어긋나지 않는다.
 * - hr-service 호출(느림)은 트랜잭션 밖에서 한다. (RoomService 와 같은 방식)
 * - 초대·나가기는 방 안에 안내(SYSTEM) 메시지로 남고, 방 멤버에게 실시간으로 나간다.
 * - 초대받은 사람도 방의 이전 메시지를 볼 수 있다. 다만 이전 메시지는 읽은 것으로 시작하므로 안 읽은 수는 늘지 않는다.
 */
@Service
@RequiredArgsConstructor
public class RoomMemberService {

    /** 안내 메시지의 발신 이름. 화면에서는 발신자 없이 가운데 안내 문구로 보인다. */
    static final String NOTICE_SENDER = "알림";
    /** 초대 안내에 이름을 다 보여 주는 최대 인원. 넘으면 "OOO님 외 N명" 으로 줄인다. */
    private static final int NAMES_SHOWN = 3;

    private final RoomService roomService;
    private final MessengerRoomRepository roomRepository;
    private final MessengerRoomMemberRepository memberRepository;
    private final MessengerMessageRepository messageRepository;
    private final MessengerIdentityResolver identityResolver;
    private final MessengerProperties properties;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;

    /** 그룹방에 직원을 초대하고 바뀐 방 정보를 돌려준다. */
    public RoomResponse invite(Principal principal, Long roomId, InviteMembersRequest request) {
        MessengerIdentity me = identityResolver.resolve(principal);

        Set<Long> requested = new LinkedHashSet<>(request.memberEmployeeIds());
        requested.remove(me.employeeId());
        if (requested.isEmpty()) {
            throw ApiException.badRequest("INVALID_MEMBER_COUNT", "초대할 직원을 1명 이상 선택해 주세요.");
        }

        // 아래 읽기는 hr-service 를 불필요하게 부르지 않으려는 사전 확인이다. 정확한 확인은 트랜잭션 안에서 다시 한다.
        MessengerRoom room = roomService.requireMemberRoom(me.tenantId(), roomId, me.employeeId());
        requireGroup(room);
        Set<Long> already = new HashSet<>(memberRepository.findEmployeeIdsByRoom(me.tenantId(), roomId));
        Set<Long> candidates = new LinkedHashSet<>(requested);
        candidates.removeAll(already);
        if (candidates.isEmpty()) {
            throw alreadyMember();
        }

        Map<Long, EmployeeInfo> infos = roomService.lookupInvitable(principal, candidates);

        try {
            tx.executeWithoutResult(status -> addMembers(me, roomId, candidates, infos));
        } catch (DataIntegrityViolationException ex) {
            // 잠금으로 거의 일어나지 않지만, 같은 직원이 동시에 들어가 uq_messenger_room_members_key 에 걸린 경우다.
            throw alreadyMember();
        }
        return roomService.getRoom(principal, roomId);
    }

    /** 내가 그룹방에서 나간다. 나가면 내 목록에서 방이 사라지고, 남은 멤버에게 안내가 간다. */
    public void leave(Principal principal, Long roomId) {
        MessengerIdentity me = identityResolver.resolve(principal);

        tx.executeWithoutResult(status -> {
            lockGroupRoom(me, roomId);
            MessengerRoomMember self = memberRepository
                    .findByTenantIdAndRoomIdAndEmployeeId(me.tenantId(), roomId, me.employeeId())
                    .orElseThrow(RoomService::roomNotFound);
            memberRepository.removeMember(me.tenantId(), roomId, me.employeeId());

            List<Long> remaining = memberRepository.findEmployeeIdsByRoom(me.tenantId(), roomId);
            // 마지막 사람이 나가면 안내를 받을 사람이 없으니 메시지를 남기지 않는다.
            if (!remaining.isEmpty()) {
                MessengerMessage notice = saveNotice(me.tenantId(), roomId, leaveNotice(self.getEmployeeName()));
                events.publishEvent(new RoomUpdatedEvent(me.tenantId(), remaining, roomId));
                events.publishEvent(new MessageCreatedEvent(me.tenantId(), remaining, MessageResponse.from(notice)));
            }
            // 나간 사람의 다른 탭·기기에서도 방이 사라지게 한다.
            events.publishEvent(new RoomLeftEvent(me.tenantId(), me.employeeId(), roomId));
        });
    }

    private void addMembers(MessengerIdentity me, Long roomId, Set<Long> candidates, Map<Long, EmployeeInfo> infos) {
        MessengerRoom room = lockGroupRoom(me, roomId);

        List<Long> current = memberRepository.findEmployeeIdsByRoom(me.tenantId(), roomId);
        Set<Long> currentSet = new HashSet<>(current);
        List<Long> fresh = candidates.stream().filter(id -> !currentSet.contains(id)).toList();
        if (fresh.isEmpty()) {
            throw alreadyMember();
        }
        int max = properties.maxGroupMembers();
        if (current.size() + fresh.size() > max) {
            throw ApiException.badRequest("TOO_MANY_MEMBERS", "그룹 대화방은 최대 " + max + "명까지 참여할 수 있습니다.");
        }

        // 초대 전에 오간 메시지는 읽은 것으로 시작한다. (새 멤버의 안 읽은 수와, 보낸 사람 화면의 안 읽은 수가 늘지 않게)
        long readUpTo = room.getLastMessageId() == null ? 0L : room.getLastMessageId();
        List<MessengerRoomMember> added = new ArrayList<>(fresh.size());
        for (Long id : fresh) {
            EmployeeInfo info = infos.get(id);
            added.add(new MessengerRoomMember(me.tenantId(), roomId, id, info.name(), info.departmentName(), readUpTo));
        }
        memberRepository.saveAllAndFlush(added);

        MessengerMessage notice = saveNotice(me.tenantId(), roomId,
                inviteNotice(me.name(), added.stream().map(MessengerRoomMember::getEmployeeName).toList()));

        List<Long> everyone = new ArrayList<>(current);
        everyone.addAll(fresh);
        events.publishEvent(new RoomCreatedEvent(me.tenantId(), fresh, roomId));
        events.publishEvent(new RoomUpdatedEvent(me.tenantId(), current, roomId));
        events.publishEvent(new MessageCreatedEvent(me.tenantId(), everyone, MessageResponse.from(notice)));
    }

    /** 방 행을 잠그고 읽는다. 방이 없거나 내가 멤버가 아니면 404, 그룹방이 아니면 400. 트랜잭션 안에서만 쓴다. */
    private MessengerRoom lockGroupRoom(MessengerIdentity me, Long roomId) {
        MessengerRoom room = roomRepository.findByTenantIdAndIdForUpdate(me.tenantId(), roomId)
                .orElseThrow(RoomService::roomNotFound);
        if (!memberRepository.existsByTenantIdAndRoomIdAndEmployeeId(me.tenantId(), roomId, me.employeeId())) {
            throw RoomService.roomNotFound();
        }
        requireGroup(room);
        return room;
    }

    private MessengerMessage saveNotice(UUID tenantId, Long roomId, String content) {
        MessengerMessage saved = messageRepository.saveAndFlush(
                MessengerMessage.system(tenantId, roomId, NOTICE_SENDER, content, null));
        roomRepository.advanceLastMessage(tenantId, roomId, saved.getId(), saved.getCreatedAt());
        return saved;
    }

    private static void requireGroup(MessengerRoom room) {
        if (room.getType() != RoomType.GROUP) {
            throw ApiException.badRequest("NOT_GROUP_ROOM", "그룹 대화방에서만 사용할 수 있습니다.");
        }
    }

    private static ApiException alreadyMember() {
        return ApiException.conflict("ALREADY_MEMBER", "이미 대화방에 있는 직원입니다.");
    }

    /** 예: "김민서님이 이수진님, 박준호님을 초대했습니다." 많으면 "김민서님이 이수진님 외 4명을 초대했습니다." */
    static String inviteNotice(String inviterName, List<String> invitedNames) {
        String who = invitedNames.size() <= NAMES_SHOWN
                ? invitedNames.stream().map(name -> name + "님").collect(Collectors.joining(", "))
                : invitedNames.get(0) + "님 외 " + (invitedNames.size() - 1) + "명";
        return inviterName + "님이 " + who + "을 초대했습니다.";
    }

    static String leaveNotice(String name) {
        return name + "님이 나갔습니다.";
    }
}

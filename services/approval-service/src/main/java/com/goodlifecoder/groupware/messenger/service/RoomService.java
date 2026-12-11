package com.goodlifecoder.groupware.messenger.service;

import com.goodlifecoder.groupware.common.client.hr.EmployeeDirectoryClient;
import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import com.goodlifecoder.groupware.messenger.config.MessengerProperties;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerMessage;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoom;
import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoomMember;
import com.goodlifecoder.groupware.messenger.domain.enums.RoomType;
import com.goodlifecoder.groupware.messenger.dto.message.MessageResponse;
import com.goodlifecoder.groupware.messenger.dto.room.CreateRoomRequest;
import com.goodlifecoder.groupware.messenger.dto.room.RoomMemberResponse;
import com.goodlifecoder.groupware.messenger.dto.room.RoomResponse;
import com.goodlifecoder.groupware.messenger.event.RoomCreatedEvent;
import com.goodlifecoder.groupware.messenger.repository.MessengerMessageRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomMemberRepository;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomMemberRepository.UnreadCount;
import com.goodlifecoder.groupware.messenger.repository.MessengerRoomRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 대화방 생성·조회.
 * hr-service 호출(느림)은 DB 트랜잭션 밖에서 하고, 쓰기는 TransactionTemplate 안에서만 한다.
 * 방은 (tenant_id, id) 로만 읽고, 멤버가 아니면 없는 방과 같은 404 로 답한다. (서비스 공통 규칙 11)
 */
@Service
@RequiredArgsConstructor
public class RoomService {

    /** hr-service ?ids= 는 한 번에 최대 200개라 여유 있게 나눠서 부른다. */
    private static final int HR_LOOKUP_CHUNK = 100;

    private final MessengerRoomRepository roomRepository;
    private final MessengerRoomMemberRepository memberRepository;
    private final MessengerMessageRepository messageRepository;
    private final EmployeeDirectoryClient employeeClient;
    private final MessengerIdentityResolver identityResolver;
    private final MessengerProperties properties;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;

    /** 생성 결과. created=false 는 이미 있던 1:1 방을 그대로 돌려준 경우다. */
    public record CreateResult(RoomResponse room, boolean created) {
    }

    private record Created(Long roomId, boolean created) {
    }

    public CreateResult createRoom(Principal principal, CreateRoomRequest request) {
        MessengerIdentity me = identityResolver.resolve(principal);

        Set<Long> others = new LinkedHashSet<>(request.memberEmployeeIds());
        others.remove(me.employeeId());
        validateRequest(request, others);

        Map<Long, EmployeeInfo> infos = lookupInvitable(principal, others);

        Created result = tx.execute(status -> {
            if (request.type() == RoomType.DIRECT) {
                long other = others.iterator().next();
                var existing = roomRepository.findByTenantIdAndDmKey(
                        me.tenantId(), MessengerRoom.dmKeyOf(me.employeeId(), other));
                if (existing.isPresent()) {
                    return new Created(existing.get().getId(), false);
                }
            }

            MessengerRoom room = request.type() == RoomType.DIRECT
                    ? MessengerRoom.direct(me.tenantId(), me.employeeId(), others.iterator().next())
                    : MessengerRoom.group(me.tenantId(), me.employeeId(), request.name().strip());
            try {
                roomRepository.saveAndFlush(room);
            } catch (DataIntegrityViolationException ex) {
                // 같은 두 사람이 동시에 1:1 방을 만든 경우 (uq_messenger_rooms_tenant_dm)
                throw ApiException.conflict("ROOM_ALREADY_EXISTS", "이미 만들어진 대화방입니다. 다시 시도해 주세요.");
            }

            List<MessengerRoomMember> members = new ArrayList<>();
            members.add(new MessengerRoomMember(me.tenantId(), room.getId(), me.employeeId(), me.name(), me.departmentName()));
            for (Long id : others) {
                EmployeeInfo info = infos.get(id);
                members.add(new MessengerRoomMember(me.tenantId(), room.getId(), id, info.name(), info.departmentName()));
            }
            memberRepository.saveAll(members);

            events.publishEvent(new RoomCreatedEvent(me.tenantId(), List.copyOf(others), room.getId()));
            return new Created(room.getId(), true);
        });

        RoomResponse response = getRoom(principal, result.roomId());
        return new CreateResult(response, result.created());
    }

    public List<RoomResponse> listMyRooms(Principal principal) {
        MessengerIdentity me = identityResolver.resolve(principal);
        List<MessengerRoom> rooms = roomRepository.findMyRooms(me.tenantId(), me.employeeId());
        return toResponses(me, rooms);
    }

    public RoomResponse getRoom(Principal principal, Long roomId) {
        MessengerIdentity me = identityResolver.resolve(principal);
        MessengerRoom room = requireMemberRoom(me.tenantId(), roomId, me.employeeId());
        return toResponses(me, List.of(room)).get(0);
    }

    /** 방이 없거나 내가 멤버가 아니면 404. 다른 회사 방도 여기서 걸러진다. */
    public MessengerRoom requireMemberRoom(UUID tenantId, Long roomId, Long employeeId) {
        MessengerRoom room = roomRepository.findByTenantIdAndId(tenantId, roomId)
                .orElseThrow(RoomService::roomNotFound);
        if (!memberRepository.existsByTenantIdAndRoomIdAndEmployeeId(tenantId, roomId, employeeId)) {
            throw roomNotFound();
        }
        return room;
    }

    public static ApiException roomNotFound() {
        return ApiException.notFound("ROOM_NOT_FOUND", "대화방을 찾을 수 없습니다.");
    }

    private void validateRequest(CreateRoomRequest request, Set<Long> others) {
        switch (request.type()) {
            case DIRECT -> {
                if (others.size() != 1) {
                    throw ApiException.badRequest("INVALID_MEMBER_COUNT", "1:1 대화는 본인 외 상대가 정확히 1명이어야 합니다.");
                }
            }
            case GROUP -> {
                if (request.name() == null || request.name().isBlank()) {
                    throw ApiException.badRequest("ROOM_NAME_REQUIRED", "그룹 대화방 이름을 입력해 주세요.");
                }
                if (others.isEmpty()) {
                    throw ApiException.badRequest("INVALID_MEMBER_COUNT", "대화 상대를 1명 이상 선택해 주세요.");
                }
                if (others.size() + 1 > properties.maxGroupMembers()) {
                    throw ApiException.badRequest("TOO_MANY_MEMBERS",
                            "그룹 대화방은 최대 " + properties.maxGroupMembers() + "명까지 만들 수 있습니다.");
                }
            }
            default -> throw ApiException.badRequest("INVALID_ROOM_TYPE", "만들 수 없는 대화방 종류입니다.");
        }
    }

    /**
     * 대화 상대로 넣을 수 있는 직원인지 hr-service 로 확인하고 직원 정보를 돌려준다. (방 만들기, 초대에서 같이 쓴다)
     * 없는 직원, 다른 회사 직원, 퇴사 후 정보가 지워진 직원은 모두 같은 400 으로 답한다.
     */
    Map<Long, EmployeeInfo> lookupInvitable(Principal principal, Collection<Long> ids) {
        Map<Long, EmployeeInfo> infos = lookupEmployees(principal, ids);
        for (Long id : ids) {
            EmployeeInfo info = infos.get(id);
            if (info == null || info.name() == null) {
                throw ApiException.badRequest("INVALID_MEMBER", "대화 상대로 지정할 수 없는 직원이 포함되어 있습니다.");
            }
        }
        return infos;
    }

    private Map<Long, EmployeeInfo> lookupEmployees(Principal principal, Collection<Long> ids) {
        Map<Long, EmployeeInfo> result = new HashMap<>();
        List<Long> all = new ArrayList<>(ids);
        for (int i = 0; i < all.size(); i += HR_LOOKUP_CHUNK) {
            List<Long> chunk = all.subList(i, Math.min(i + HR_LOOKUP_CHUNK, all.size()));
            result.putAll(employeeClient.getByIds(principal, chunk));
        }
        return result;
    }

    /** 방 목록을 멤버·마지막 메시지·안 읽은 수와 함께 한 번에 만든다. (방마다 쿼리하지 않는다) */
    private List<RoomResponse> toResponses(MessengerIdentity me, List<MessengerRoom> rooms) {
        if (rooms.isEmpty()) {
            return List.of();
        }
        List<Long> roomIds = rooms.stream().map(MessengerRoom::getId).toList();

        Map<Long, List<MessengerRoomMember>> membersByRoom = memberRepository
                .findByTenantIdAndRoomIdIn(me.tenantId(), roomIds).stream()
                .sorted(Comparator.comparing(MessengerRoomMember::getId))
                .collect(Collectors.groupingBy(MessengerRoomMember::getRoomId, LinkedHashMap::new, Collectors.toList()));

        List<Long> lastIds = rooms.stream().map(MessengerRoom::getLastMessageId).filter(java.util.Objects::nonNull).toList();
        Map<Long, MessengerMessage> lastMessages = lastIds.isEmpty() ? Map.of()
                : messageRepository.findByTenantIdAndIdIn(me.tenantId(), lastIds).stream()
                .collect(Collectors.toMap(MessengerMessage::getId, m -> m));

        Map<Long, Long> unread = memberRepository.countUnread(me.tenantId(), me.employeeId(), roomIds).stream()
                .collect(Collectors.toMap(UnreadCount::getRoomId, UnreadCount::getUnread));

        List<RoomResponse> responses = new ArrayList<>(rooms.size());
        for (MessengerRoom room : rooms) {
            List<MessengerRoomMember> members = membersByRoom.getOrDefault(room.getId(), List.of());
            MessengerMessage last = room.getLastMessageId() == null ? null : lastMessages.get(room.getLastMessageId());
            responses.add(new RoomResponse(
                    room.getId(),
                    room.getType(),
                    displayName(room, members, me.employeeId()),
                    members.stream()
                            .map(m -> new RoomMemberResponse(m.getEmployeeId(), m.getEmployeeName(), m.getDepartmentName(),
                                    m.getLastReadMessageId()))
                            .toList(),
                    last == null ? null : MessageResponse.from(last),
                    unread.getOrDefault(room.getId(), 0L),
                    room.getLastMessageAt(),
                    room.getCreatedAt()
            ));
        }
        return responses;
    }

    private static String displayName(MessengerRoom room, List<MessengerRoomMember> members, Long viewerEmployeeId) {
        return switch (room.getType()) {
            case GROUP -> room.getName();
            case SYSTEM -> "알림";
            case DIRECT -> members.stream()
                    .filter(m -> !m.getEmployeeId().equals(viewerEmployeeId))
                    .map(MessengerRoomMember::getEmployeeName)
                    .findFirst()
                    .orElse("(알 수 없음)");
        };
    }
}

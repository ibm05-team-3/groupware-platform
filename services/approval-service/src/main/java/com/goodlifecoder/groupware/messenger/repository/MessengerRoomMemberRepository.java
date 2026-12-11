package com.goodlifecoder.groupware.messenger.repository;

import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoomMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MessengerRoomMemberRepository extends JpaRepository<MessengerRoomMember, Long> {

    boolean existsByTenantIdAndRoomIdAndEmployeeId(UUID tenantId, Long roomId, Long employeeId);

    Optional<MessengerRoomMember> findByTenantIdAndRoomIdAndEmployeeId(UUID tenantId, Long roomId, Long employeeId);

    /** 방에서 한 명을 뺀다. 지운 행 수를 돌려준다. */
    @Modifying(flushAutomatically = true)
    @Query("""
            delete from MessengerRoomMember m
            where m.tenantId = :tenantId and m.roomId = :roomId and m.employeeId = :employeeId
            """)
    int removeMember(@Param("tenantId") UUID tenantId, @Param("roomId") Long roomId,
                     @Param("employeeId") Long employeeId);

    List<MessengerRoomMember> findByTenantIdAndRoomIdIn(UUID tenantId, Collection<Long> roomIds);

    @Query("select m.employeeId from MessengerRoomMember m where m.tenantId = :tenantId and m.roomId = :roomId")
    List<Long> findEmployeeIdsByRoom(@Param("tenantId") UUID tenantId, @Param("roomId") Long roomId);

    /** 방별 안 읽은 메시지 수 (내가 보낸 메시지는 제외). 안 읽은 게 없는 방은 결과에 없다. */
    @Query("""
            select me.roomId as roomId, count(msg.id) as unread
            from MessengerRoomMember me, MessengerMessage msg
            where me.tenantId = :tenantId and me.employeeId = :employeeId and me.roomId in :roomIds
              and msg.tenantId = me.tenantId and msg.roomId = me.roomId
              and msg.id > me.lastReadMessageId
              and (msg.senderEmployeeId is null or msg.senderEmployeeId <> :employeeId)
            group by me.roomId
            """)
    List<UnreadCount> countUnread(@Param("tenantId") UUID tenantId, @Param("employeeId") Long employeeId,
                                  @Param("roomIds") Collection<Long> roomIds);

    /** 읽음 위치를 올린다. 이미 같거나 더 큰 값이면 0 을 돌려준다. */
    @Modifying
    @Query("""
            update MessengerRoomMember m set m.lastReadMessageId = :messageId
            where m.tenantId = :tenantId and m.roomId = :roomId and m.employeeId = :employeeId
              and m.lastReadMessageId < :messageId
            """)
    int advanceLastRead(@Param("tenantId") UUID tenantId, @Param("roomId") Long roomId,
                        @Param("employeeId") Long employeeId, @Param("messageId") long messageId);

    interface UnreadCount {
        Long getRoomId();

        Long getUnread();
    }
}

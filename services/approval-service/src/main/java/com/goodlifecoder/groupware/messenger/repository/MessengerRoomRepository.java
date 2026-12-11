package com.goodlifecoder.groupware.messenger.repository;

import com.goodlifecoder.groupware.messenger.domain.entity.MessengerRoom;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 모든 조회는 tenant_id 를 함께 건다. (서비스 공통 규칙 2) */
public interface MessengerRoomRepository extends JpaRepository<MessengerRoom, Long> {

    Optional<MessengerRoom> findByTenantIdAndId(UUID tenantId, Long id);

    Optional<MessengerRoom> findByTenantIdAndDmKey(UUID tenantId, String dmKey);

    /**
     * 멤버를 넣거나 빼기 전에 방 행을 잠그고 읽는다. 같은 방의 초대·나가기가 동시에 들어와도
     * 최대 인원과 멤버 목록이 어긋나지 않게, 한 번에 하나씩 처리된다. 트랜잭션 안에서만 쓴다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from MessengerRoom r where r.tenantId = :tenantId and r.id = :id")
    Optional<MessengerRoom> findByTenantIdAndIdForUpdate(@Param("tenantId") UUID tenantId, @Param("id") Long id);

    /** 내가 멤버인 방. 최근 메시지가 있는 방이 먼저 온다. */
    @Query("""
            select r from MessengerRoom r
            where r.tenantId = :tenantId
              and r.id in (select m.roomId from MessengerRoomMember m
                           where m.tenantId = :tenantId and m.employeeId = :employeeId)
            order by coalesce(r.lastMessageAt, r.createdAt) desc, r.id desc
            """)
    List<MessengerRoom> findMyRooms(@Param("tenantId") UUID tenantId, @Param("employeeId") Long employeeId);

    /**
     * 목록 정렬·미리보기용 마지막 메시지 위치를 올린다.
     * 동시에 두 메시지가 저장돼도 더 작은 id 가 나중에 덮어쓰지 못하도록 조건부 UPDATE 로 처리한다.
     */
    @Modifying
    @Query("""
            update MessengerRoom r set r.lastMessageId = :messageId, r.lastMessageAt = :at, r.updatedAt = :at
            where r.tenantId = :tenantId and r.id = :roomId
              and (r.lastMessageId is null or r.lastMessageId < :messageId)
            """)
    int advanceLastMessage(@Param("tenantId") UUID tenantId, @Param("roomId") Long roomId,
                           @Param("messageId") Long messageId, @Param("at") Instant at);
}

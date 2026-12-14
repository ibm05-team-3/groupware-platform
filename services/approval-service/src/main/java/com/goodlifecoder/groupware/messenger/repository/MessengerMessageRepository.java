package com.goodlifecoder.groupware.messenger.repository;

import com.goodlifecoder.groupware.messenger.domain.entity.MessengerMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MessengerMessageRepository extends JpaRepository<MessengerMessage, Long> {

    List<MessengerMessage> findByTenantIdAndIdIn(UUID tenantId, Collection<Long> ids);

    Optional<MessengerMessage> findByTenantIdAndRoomIdAndSenderEmployeeIdAndClientMsgId(
            UUID tenantId, Long roomId, Long senderEmployeeId, UUID clientMsgId);

    /** 가장 최근부터 (처음 화면 진입). */
    List<MessengerMessage> findByTenantIdAndRoomIdOrderByIdDesc(UUID tenantId, Long roomId, Pageable pageable);

    /** beforeId 보다 오래된 것 (위로 스크롤). */
    List<MessengerMessage> findByTenantIdAndRoomIdAndIdLessThanOrderByIdDesc(
            UUID tenantId, Long roomId, Long beforeId, Pageable pageable);

    /** afterId 보다 새로운 것 (WebSocket 재연결 뒤 놓친 메시지 보충). */
    List<MessengerMessage> findByTenantIdAndRoomIdAndIdGreaterThanOrderByIdAsc(
            UUID tenantId, Long roomId, Long afterId, Pageable pageable);
}

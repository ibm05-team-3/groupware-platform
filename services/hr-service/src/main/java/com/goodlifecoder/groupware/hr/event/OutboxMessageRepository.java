package com.goodlifecoder.groupware.hr.event;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** 회사 목록만 전체에서 고르고, 메시지는 회사(tenantId) 안에서만 읽고 지운다 (팀 규칙: 배치도 tenant_id 안에서) */
public interface OutboxMessageRepository extends JpaRepository<OutboxMessage, Long> {

    @Query("select distinct o.tenantId from OutboxMessage o")
    List<UUID> findTenantIds();

    List<OutboxMessage> findTop100ByTenantIdOrderByIdAsc(UUID tenantId);

    @Modifying
    @Transactional
    @Query("delete from OutboxMessage o where o.id = :id and o.tenantId = :tenantId")
    void deleteSent(@Param("tenantId") UUID tenantId, @Param("id") Long id);

    @Modifying
    @Transactional
    @Query("update OutboxMessage o set o.attempts = o.attempts + 1 where o.id = :id and o.tenantId = :tenantId")
    void increaseAttempts(@Param("tenantId") UUID tenantId, @Param("id") Long id);
}

package com.goodlifecoder.groupware.tenant.repository;

import com.goodlifecoder.groupware.tenant.entity.InvitationEntity;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

/**
 * 수락 전 직원 초대.
 */
public interface InvitationRepository extends JpaRepository<InvitationEntity, UUID> {

    /** 토큰 해시로 초대를 잠그고 읽는다. 없거나 이미 지운 토큰은 비운다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InvitationEntity> findByTokenHash(String tokenHash);
}

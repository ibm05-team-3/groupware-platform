package com.goodlifecoder.groupware.tenant.repository;

import com.goodlifecoder.groupware.tenant.entity.InvitationEntity;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 수락 전 직원 초대.
 */
public interface InvitationRepository extends JpaRepository<InvitationEntity, UUID> {

    /** 토큰 해시로 초대를 잠그고 읽는다. 없거나 이미 지운 토큰은 비운다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InvitationEntity> findByTokenHash(String tokenHash);

    /** 한 테넌트에서 같은 메일의 대기 초대는 하나다. */
    Optional<InvitationEntity> findByTenant_IdAndEmail(UUID tenantId, String email);

    /** 이 테넌트의 수락 전 초대. 이메일 순이다. */
    List<InvitationEntity> findByTenant_IdOrderByEmailAsc(UUID tenantId);

    /** 배정이 끝난 직원 번호를 다른 초대 행에서 비운다. */
    @Modifying(clearAutomatically = true)
    @Query("""
            update InvitationEntity invitation
               set invitation.employeeId = null
             where invitation.tenant.id = :tenantId
               and invitation.employeeId = :employeeId
            """)
    int clearEmployeeId(@Param("tenantId") UUID tenantId, @Param("employeeId") Long employeeId);
}

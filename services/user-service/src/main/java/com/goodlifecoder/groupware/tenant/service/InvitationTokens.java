package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.security.dao.RefreshTokenDAO;
import com.goodlifecoder.groupware.tenant.entity.InvitationEntity;
import com.goodlifecoder.groupware.tenant.repository.InvitationRepository;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 초대 토큰으로 대기 행을 찾는다.
 */
@Service
@RequiredArgsConstructor
public class InvitationTokens {

    private final InvitationRepository invitations;

    /** 토큰이 없으면 비운다. */
    @Transactional
    public Optional<InvitationEntity> findUsable(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        return invitations.findByTokenHash(RefreshTokenDAO.hash(rawToken.trim()));
    }
}

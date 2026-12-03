package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.dao.RefreshTokenDAO;
import com.goodlifecoder.groupware.tenant.entity.InvitationEntity;
import com.goodlifecoder.groupware.tenant.repository.InvitationRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class InvitationTokensTest {

    private static final String RAW_TOKEN = "raw-token";
    private final InvitationRepository invitations = org.mockito.Mockito.mock(InvitationRepository.class);
    private final InvitationTokens tokens = new InvitationTokens(invitations);

    @Test
    void findsTheInviteByToken() {
        InvitationEntity invitation = InvitationEntity.builder().email("person@example.com").build();
        when(invitations.findByTokenHash(RefreshTokenDAO.hash(RAW_TOKEN))).thenReturn(Optional.of(invitation));

        assertThat(tokens.findUsable(" " + RAW_TOKEN + " ")).contains(invitation);
    }

    @Test
    void returnsEmptyWhenTheTokenIsMissing() {
        when(invitations.findByTokenHash(RefreshTokenDAO.hash(RAW_TOKEN))).thenReturn(Optional.empty());

        assertThat(tokens.findUsable(RAW_TOKEN)).isEmpty();
    }
}

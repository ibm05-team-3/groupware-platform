package com.goodlifecoder.groupware.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.user.entity.SocialProviderType;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.SocialAccountRepository;
import com.goodlifecoder.groupware.user.service.AccountSocialService.InvalidProviderException;
import com.goodlifecoder.groupware.user.service.AccountSocialService.LastLoginException;
import com.goodlifecoder.groupware.user.service.AccountSocialService.NotLinkedException;
import com.goodlifecoder.groupware.user.service.AccountSocialService.SocialLinks;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccountSocialServiceTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000008");

    private final SocialAccountRepository socialAccounts = mock(SocialAccountRepository.class);
    private final AccountSocialService service = new AccountSocialService(socialAccounts);

    @Test
    void linksReportsEachProvider() {
        when(socialAccounts.findProviderTypesByUserId(USER_ID))
                .thenReturn(List.of(SocialProviderType.GOOGLE, SocialProviderType.NAVER));

        SocialLinks links = service.links(user(null));

        assertThat(links.google()).isTrue();
        assertThat(links.naver()).isTrue();
    }

    @Test
    void hasPasswordIgnoresABlankPassword() {
        assertThat(service.hasPassword(UserEntity.builder().password("hash").build())).isTrue();
        assertThat(service.hasPassword(UserEntity.builder().password("  ").build())).isFalse();
        assertThat(service.hasPassword(UserEntity.builder().build())).isFalse();
    }

    @Test
    void unlinkRemovesGoogleWhenAPasswordRemains() {
        when(socialAccounts.findProviderTypesByUserId(USER_ID)).thenReturn(List.of(SocialProviderType.GOOGLE));
        when(socialAccounts.deleteByUserIdAndProvider(USER_ID, SocialProviderType.GOOGLE)).thenReturn(1);

        service.unlink(user("hash"), "google");

        verify(socialAccounts).deleteByUserIdAndProvider(USER_ID, SocialProviderType.GOOGLE);
    }

    @Test
    void unlinkRemovesNaverWhenGoogleRemains() {
        when(socialAccounts.findProviderTypesByUserId(USER_ID))
                .thenReturn(List.of(SocialProviderType.GOOGLE, SocialProviderType.NAVER));
        when(socialAccounts.deleteByUserIdAndProvider(USER_ID, SocialProviderType.NAVER)).thenReturn(1);

        service.unlink(user(null), "NAVER");

        verify(socialAccounts).deleteByUserIdAndProvider(USER_ID, SocialProviderType.NAVER);
    }

    @Test
    void unlinkRejectsTheLastSocialLogin() {
        when(socialAccounts.findProviderTypesByUserId(USER_ID)).thenReturn(List.of(SocialProviderType.NAVER));

        assertThatThrownBy(() -> service.unlink(user(null), "naver"))
                .isInstanceOf(LastLoginException.class);

        verify(socialAccounts, never()).deleteByUserIdAndProvider(any(), any());
    }

    @Test
    void unlinkRejectsABlankPasswordAsALoginMethod() {
        when(socialAccounts.findProviderTypesByUserId(USER_ID)).thenReturn(List.of(SocialProviderType.GOOGLE));

        assertThatThrownBy(() -> service.unlink(user("  "), "google"))
                .isInstanceOf(LastLoginException.class);
    }

    @Test
    void unlinkRejectsAMissingLink() {
        when(socialAccounts.findProviderTypesByUserId(USER_ID)).thenReturn(List.of());

        assertThatThrownBy(() -> service.unlink(user("hash"), "google"))
                .isInstanceOf(NotLinkedException.class);

        verify(socialAccounts, never()).deleteByUserIdAndProvider(any(), any());
    }

    @Test
    void unlinkTreatsALostRowAsNotLinked() {
        when(socialAccounts.findProviderTypesByUserId(USER_ID)).thenReturn(List.of(SocialProviderType.GOOGLE));
        when(socialAccounts.deleteByUserIdAndProvider(USER_ID, SocialProviderType.GOOGLE)).thenReturn(0);

        assertThatThrownBy(() -> service.unlink(user("hash"), "google"))
                .isInstanceOf(NotLinkedException.class);
    }

    @Test
    void unlinkRejectsAnUnknownProvider() {
        assertThatThrownBy(() -> service.unlink(user("hash"), "kakao"))
                .isInstanceOf(InvalidProviderException.class);

        verifyNoInteractions(socialAccounts);
    }

    private static UserEntity user(String password) {
        return UserEntity.builder().id(USER_ID).email("person@example.com").password(password).build();
    }
}

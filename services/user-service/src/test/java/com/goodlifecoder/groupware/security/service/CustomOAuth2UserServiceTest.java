package com.goodlifecoder.groupware.security.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.entity.CustomOAuth2User;
import com.goodlifecoder.groupware.security.oauth.InvitationOAuth;
import com.goodlifecoder.groupware.tenant.entity.InvitationEntity;
import com.goodlifecoder.groupware.tenant.service.InvitationTokens;
import com.goodlifecoder.groupware.user.entity.SocialProviderType;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.entity.UserSocialAccountEntity;
import com.goodlifecoder.groupware.user.entity.UserSocialAccountId;
import com.goodlifecoder.groupware.user.repository.SocialAccountRepository;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class CustomOAuth2UserServiceTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final String RAW_TOKEN = "raw-token";
    private static final String PROVIDER_ID = "google-sub";

    private final SocialAccountRepository socialAccounts = mock(SocialAccountRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final RootSignupService rootSignups = mock(RootSignupService.class);
    private final InvitationTokens invitationTokens = mock(InvitationTokens.class);
    private final CustomOAuth2UserService service =
            new CustomOAuth2UserService(socialAccounts, users, rootSignups, invitationTokens);

    @AfterEach
    void resetRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void invitationLoginUsesTheLinkedAccountWhenItsEmailMatches() {
        invitationToken();
        UserEntity user = UserEntity.builder().id(USER_ID).email(" Person@Example.com ").build();
        when(invitationTokens.findUsable(RAW_TOKEN))
                .thenReturn(Optional.of(InvitationEntity.builder().email("person@example.com").build()));
        when(socialAccounts.findById(new UserSocialAccountId(SocialProviderType.GOOGLE, PROVIDER_ID)))
                .thenReturn(Optional.of(linked(user)));

        CustomOAuth2User loggedIn = service.loadLinkedUser(
                "google", Map.of("sub", PROVIDER_ID, "email", "other@gmail.com"));

        assertThat(loggedIn.getName()).isEqualTo(USER_ID.toString());
        verify(users, never()).save(any());
        verify(socialAccounts, never()).save(any());
        verify(rootSignups, never()).completeWithSocial(any(), any(), any());
    }

    @Test
    void invitationLoginRejectsAMissingSocialAccountWhenTheProviderEmailDiffers() {
        invitationToken();
        when(invitationTokens.findUsable(RAW_TOKEN))
                .thenReturn(Optional.of(InvitationEntity.builder().email("person@example.com").build()));
        when(socialAccounts.findById(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.loadLinkedUser("google", Map.of("sub", PROVIDER_ID)))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .extracting(ex -> ((OAuth2AuthenticationException) ex).getError().getErrorCode())
                .isEqualTo("소셜 계정 이메일이 초대 메일과 다릅니다.");

        verify(users, never()).save(any());
        verify(socialAccounts, never()).save(any());
    }

    @Test
    void invitationLoginCreatesAnAccountWhenTheProviderEmailMatches() {
        invitationToken();
        UserEntity created = UserEntity.builder().id(USER_ID).email("person@example.com").enabled(true).build();
        when(invitationTokens.findUsable(RAW_TOKEN))
                .thenReturn(Optional.of(InvitationEntity.builder().email("person@example.com").build()));
        when(socialAccounts.findById(any())).thenReturn(Optional.empty());
        when(users.findByEmail("person@example.com")).thenReturn(Optional.empty());
        when(users.save(any())).thenReturn(created);

        CustomOAuth2User loggedIn = service.loadLinkedUser(
                "google", Map.of("sub", PROVIDER_ID, "email", "Person@Example.com"));

        assertThat(loggedIn.getName()).isEqualTo(USER_ID.toString());
        verify(users).save(any());
        verify(socialAccounts).save(any());
    }

    @Test
    void invitationLoginLinksAnExistingAccountWhenTheProviderEmailMatches() {
        invitationToken();
        UserEntity existing = UserEntity.builder().id(USER_ID).email("person@example.com").build();
        when(invitationTokens.findUsable(RAW_TOKEN))
                .thenReturn(Optional.of(InvitationEntity.builder().email("person@example.com").build()));
        when(socialAccounts.findById(any())).thenReturn(Optional.empty());
        when(users.findByEmail("person@example.com")).thenReturn(Optional.of(existing));

        CustomOAuth2User loggedIn = service.loadLinkedUser(
                "google", Map.of("sub", PROVIDER_ID, "email", "person@example.com"));

        assertThat(loggedIn.getName()).isEqualTo(USER_ID.toString());
        verify(users, never()).save(any());
        verify(socialAccounts).save(any());
    }

    @Test
    void invitationLoginFillsABlankEmailWhenTheProviderEmailMatches() {
        invitationToken();
        UserEntity blank = UserEntity.builder().id(USER_ID).build();
        when(invitationTokens.findUsable(RAW_TOKEN))
                .thenReturn(Optional.of(InvitationEntity.builder().email("person@example.com").build()));
        when(socialAccounts.findById(any())).thenReturn(Optional.of(linked(blank)));
        when(users.findByEmail("person@example.com")).thenReturn(Optional.empty());
        when(users.save(blank)).thenReturn(blank);

        CustomOAuth2User loggedIn = service.loadLinkedUser(
                "google", Map.of("sub", PROVIDER_ID, "email", "person@example.com"));

        assertThat(blank.getEmail()).isEqualTo("person@example.com");
        assertThat(loggedIn.getName()).isEqualTo(USER_ID.toString());
        verify(socialAccounts, never()).save(any());
    }

    @Test
    void invitationLoginRejectsADifferentAccountEmail() {
        invitationToken();
        UserEntity user = UserEntity.builder().id(USER_ID).email("other@gmail.com").build();
        when(invitationTokens.findUsable(RAW_TOKEN))
                .thenReturn(Optional.of(InvitationEntity.builder().email("person@example.com").build()));
        when(socialAccounts.findById(any())).thenReturn(Optional.of(linked(user)));

        assertThatThrownBy(() -> service.loadLinkedUser(
                "google", Map.of("sub", PROVIDER_ID, "email", "person@example.com")))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .extracting(ex -> ((OAuth2AuthenticationException) ex).getError().getErrorCode())
                .isEqualTo("소셜 계정 이메일이 초대 메일과 다릅니다.");

        verify(users, never()).save(any());
        verify(socialAccounts, never()).save(any());
    }

    @Test
    void invitationLoginRejectsAnAccountWithoutAnEmail() {
        invitationToken();
        when(invitationTokens.findUsable(RAW_TOKEN))
                .thenReturn(Optional.of(InvitationEntity.builder().email("person@example.com").build()));
        when(socialAccounts.findById(any()))
                .thenReturn(Optional.of(linked(UserEntity.builder().id(USER_ID).build())));

        assertThatThrownBy(() -> service.loadLinkedUser("google", Map.of("sub", PROVIDER_ID)))
                .isInstanceOf(OAuth2AuthenticationException.class);

        verify(users, never()).save(any());
        verify(socialAccounts, never()).save(any());
    }

    @Test
    void invitationLoginRejectsAnUnknownToken() {
        invitationToken();
        when(invitationTokens.findUsable(RAW_TOKEN)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.loadLinkedUser("google", Map.of("sub", PROVIDER_ID)))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .extracting(ex -> ((OAuth2AuthenticationException) ex).getError().getErrorCode())
                .isEqualTo("초대 토큰이 없거나 이미 수락한 초대입니다.");

        verify(socialAccounts, never()).findById(any());
        verify(users, never()).save(any());
    }

    @Test
    void aSocialLoginWithoutAnInvitationTokenStillCreatesAnAccount() {
        when(socialAccounts.findById(any())).thenReturn(Optional.empty());
        when(users.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.loadLinkedUser("google", Map.of("sub", PROVIDER_ID));

        verify(users).save(any());
        verify(socialAccounts).save(any());
        verify(invitationTokens, never()).findUsable(any());
    }

    private static void invitationToken() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(InvitationOAuth.PARAMETER, RAW_TOKEN);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static UserSocialAccountEntity linked(UserEntity user) {
        return UserSocialAccountEntity.builder()
                .id(new UserSocialAccountId(SocialProviderType.GOOGLE, PROVIDER_ID))
                .user(user)
                .build();
    }
}

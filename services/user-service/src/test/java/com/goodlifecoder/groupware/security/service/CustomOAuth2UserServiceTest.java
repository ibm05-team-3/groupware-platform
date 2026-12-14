package com.goodlifecoder.groupware.security.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.mockito.ArgumentCaptor;

import com.goodlifecoder.groupware.security.entity.CustomOAuth2User;
import com.goodlifecoder.groupware.security.oauth.AccountLinkOAuth;
import com.goodlifecoder.groupware.security.oauth.InvitationOAuth;
import com.goodlifecoder.groupware.security.oauth.RootSignupOAuth;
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
        verify(rootSignups, never()).completeWithSocial(any(), any());
    }

    @Test
    void invitationLoginStoresTheInvitationEmailWhenTheProviderEmailDiffers() {
        invitationToken();
        when(invitationTokens.findUsable(RAW_TOKEN))
                .thenReturn(Optional.of(InvitationEntity.builder().email("person@example.com").build()));
        when(socialAccounts.findById(any())).thenReturn(Optional.empty());
        when(users.findByEmail("person@example.com")).thenReturn(Optional.empty());
        when(users.save(any())).thenAnswer(invocation -> {
            UserEntity saved = invocation.getArgument(0);
            return UserEntity.builder().id(USER_ID).email(saved.getEmail()).enabled(true).build();
        });

        CustomOAuth2User loggedIn = service.loadLinkedUser(
                "google", Map.of("sub", PROVIDER_ID, "email", "other@gmail.com"));

        ArgumentCaptor<UserEntity> stored = ArgumentCaptor.forClass(UserEntity.class);
        verify(users).save(stored.capture());
        assertThat(stored.getValue().getEmail()).isEqualTo("person@example.com");
        assertThat(loggedIn.getName()).isEqualTo(USER_ID.toString());
        verify(socialAccounts).save(any());
    }

    @Test
    void invitationLoginLinksTheAccountThatAlreadyHasTheInvitationEmail() {
        invitationToken();
        UserEntity existing = UserEntity.builder().id(USER_ID).email("person@example.com").build();
        when(invitationTokens.findUsable(RAW_TOKEN))
                .thenReturn(Optional.of(InvitationEntity.builder().email("person@example.com").build()));
        when(socialAccounts.findById(any())).thenReturn(Optional.empty());
        when(users.findByEmail("person@example.com")).thenReturn(Optional.of(existing));

        CustomOAuth2User loggedIn = service.loadLinkedUser("google", Map.of("sub", PROVIDER_ID));

        assertThat(loggedIn.getName()).isEqualTo(USER_ID.toString());
        verify(users, never()).save(any());
        verify(socialAccounts).save(any());
    }

    @Test
    void invitationLoginUsesTheMemberAlreadyLinkedToTheSocialAccount() {
        invitationToken();
        UserEntity user = UserEntity.builder().id(USER_ID).email("other@gmail.com").build();
        when(invitationTokens.findUsable(RAW_TOKEN))
                .thenReturn(Optional.of(InvitationEntity.builder().email("person@example.com").build()));
        when(socialAccounts.findById(any())).thenReturn(Optional.of(linked(user)));

        CustomOAuth2User loggedIn = service.loadLinkedUser(
                "google", Map.of("sub", PROVIDER_ID, "email", "person@example.com"));

        assertThat(loggedIn.getName()).isEqualTo(USER_ID.toString());
        assertThat(user.getEmail()).isEqualTo("other@gmail.com");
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
    void rootSignupUsesTheVerifiedAccountWhenTheSocialEmailDiffers() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(RootSignupOAuth.PARAMETER, "signup-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        UserSocialAccountId socialId = new UserSocialAccountId(SocialProviderType.GOOGLE, PROVIDER_ID);
        UserEntity created = UserEntity.builder().id(USER_ID).email("root@acme.com").enabled(true).build();
        when(rootSignups.completeWithSocial("signup-token", socialId)).thenReturn(created);

        CustomOAuth2User loggedIn = service.loadLinkedUser(
                "google", Map.of("sub", PROVIDER_ID, "email", "other@gmail.com"));

        assertThat(loggedIn.getName()).isEqualTo(USER_ID.toString());
        verify(rootSignups).completeWithSocial("signup-token", socialId);
        verify(users, never()).save(any());
        verify(socialAccounts, never()).save(any());
    }

    @Test
    void accountLinkAttachesTheSocialAccountToTheSessionUser() {
        accountLink(USER_ID.toString());
        UserEntity user = UserEntity.builder().id(USER_ID).enabled(true).build();
        when(users.findById(USER_ID)).thenReturn(Optional.of(user));
        when(socialAccounts.findById(any())).thenReturn(Optional.empty());

        CustomOAuth2User loggedIn = service.loadLinkedUser("google", Map.of("sub", PROVIDER_ID));

        assertThat(loggedIn.getName()).isEqualTo(USER_ID.toString());
        verify(socialAccounts).save(any());
        verify(users, never()).save(any());
        verify(invitationTokens, never()).findUsable(any());
        verify(rootSignups, never()).completeWithSocial(any(), any());
    }

    @Test
    void accountLinkDoesNotSaveAgainWhenTheSameUserAlreadyHasIt() {
        accountLink(USER_ID.toString());
        UserEntity user = UserEntity.builder().id(USER_ID).enabled(true).build();
        when(users.findById(USER_ID)).thenReturn(Optional.of(user));
        when(socialAccounts.findById(any())).thenReturn(Optional.of(linked(user)));

        CustomOAuth2User loggedIn = service.loadLinkedUser("google", Map.of("sub", PROVIDER_ID));

        assertThat(loggedIn.getName()).isEqualTo(USER_ID.toString());
        verify(socialAccounts, never()).save(any());
        verify(users, never()).save(any());
    }

    @Test
    void accountLinkRejectsASocialAccountOwnedBySomeoneElse() {
        accountLink(USER_ID.toString());
        UserEntity user = UserEntity.builder().id(USER_ID).enabled(true).build();
        UserEntity other = UserEntity.builder()
                .id(UUID.fromString("00000000-0000-0000-0000-0000000000cc"))
                .enabled(true)
                .build();
        when(users.findById(USER_ID)).thenReturn(Optional.of(user));
        when(socialAccounts.findById(any())).thenReturn(Optional.of(linked(other)));

        assertThatThrownBy(() -> service.loadLinkedUser("google", Map.of("sub", PROVIDER_ID)))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .extracting(ex -> ((OAuth2AuthenticationException) ex).getError().getErrorCode())
                .isEqualTo("소셜 계정이 다른 회원에 연결되어 있습니다.");

        verify(socialAccounts, never()).save(any());
        verify(users, never()).save(any());
    }

    @Test
    void accountLinkWithoutASessionDoesNotCreateAUser() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(AccountLinkOAuth.PARAMETER, "1");
        request.setAttribute(AccountLinkOAuth.USER, "");
        request.setAttribute(InvitationOAuth.PARAMETER, RAW_TOKEN);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThatThrownBy(() -> service.loadLinkedUser("google", Map.of("sub", PROVIDER_ID)))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .extracting(ex -> ((OAuth2AuthenticationException) ex).getError().getErrorCode())
                .isEqualTo("로그인 세션이 없습니다.");

        verify(users, never()).save(any());
        verify(socialAccounts, never()).save(any());
        verify(invitationTokens, never()).findUsable(any());
    }

    @Test
    void accountLinkRejectsADisabledSessionUser() {
        accountLink(USER_ID.toString());
        when(users.findById(USER_ID)).thenReturn(Optional.of(UserEntity.builder().id(USER_ID).enabled(false).build()));

        assertThatThrownBy(() -> service.loadLinkedUser("naver", Map.of("id", "naver-id")))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .extracting(ex -> ((OAuth2AuthenticationException) ex).getError().getErrorCode())
                .isEqualTo("로그인 세션이 없습니다.");

        verify(users, never()).save(any());
        verify(socialAccounts, never()).save(any());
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

    private static void accountLink(String userId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(AccountLinkOAuth.PARAMETER, "1");
        request.setAttribute(AccountLinkOAuth.USER, userId);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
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

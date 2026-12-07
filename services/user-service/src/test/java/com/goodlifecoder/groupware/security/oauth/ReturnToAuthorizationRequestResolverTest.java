package com.goodlifecoder.groupware.security.oauth;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReturnToAuthorizationRequestResolverTest {

    private static final String AUTHORIZATION_URI =
            "https://accounts.google.com/o/oauth2/v2/auth?state=state-1&code_challenge=challenge";

    @Test
    void storesReturnPathWithoutChangingTheProviderRequest() {
        OAuth2AuthorizationRequest original = authorizationRequest();
        ReturnToAuthorizationRequestResolver resolver =
                new ReturnToAuthorizationRequestResolver(delegate(original));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter(SocialReturnPath.ATTRIBUTE, "/community?tab=1");

        OAuth2AuthorizationRequest resolved = resolver.resolve(request);

        assertEquals("/community?tab=1", resolved.getAttribute(SocialReturnPath.ATTRIBUTE));
        assertEquals("google", resolved.getAttribute(OAuth2ParameterNames.REGISTRATION_ID));
        assertEquals("verifier", resolved.getAttribute(PkceParameterNames.CODE_VERIFIER));
        assertEquals("challenge", resolved.getAdditionalParameters().get(PkceParameterNames.CODE_CHALLENGE));
        assertEquals(AUTHORIZATION_URI, resolved.getAuthorizationRequestUri());
        assertNull(resolved.getAdditionalParameters().get(SocialReturnPath.ATTRIBUTE));
    }

    @Test
    void dropsUnsafeReturnPath() {
        OAuth2AuthorizationRequest original = authorizationRequest();
        ReturnToAuthorizationRequestResolver resolver =
                new ReturnToAuthorizationRequestResolver(delegate(original));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter(SocialReturnPath.ATTRIBUTE, "//evil.example");

        assertSame(original, resolver.resolve(request));
    }

    @Test
    void platformResolverKeepsReturnPathAndDropsRootSignupToken() {
        OAuth2AuthorizationRequest original = authorizationRequest();
        ReturnToAuthorizationRequestResolver resolver =
                new ReturnToAuthorizationRequestResolver(delegate(original), false);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter(SocialReturnPath.ATTRIBUTE, "/hq");
        request.setParameter(RootSignupOAuth.PARAMETER, "signup-token");
        request.setParameter(InvitationOAuth.PARAMETER, "invite-token");

        OAuth2AuthorizationRequest resolved = resolver.resolve(request);

        assertEquals("/hq", resolved.getAttribute(SocialReturnPath.ATTRIBUTE));
        assertNull(resolved.getAttribute(RootSignupOAuth.PARAMETER));
        assertNull(resolved.getAttribute(InvitationOAuth.PARAMETER));
        assertEquals(AUTHORIZATION_URI, resolved.getAuthorizationRequestUri());
    }

    @Test
    void storesTheInvitationTokenWithTheReturnPath() {
        OAuth2AuthorizationRequest original = authorizationRequest();
        ReturnToAuthorizationRequestResolver resolver =
                new ReturnToAuthorizationRequestResolver(delegate(original));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter(SocialReturnPath.ATTRIBUTE, "/invitations/accept?token=raw");
        request.setParameter(InvitationOAuth.PARAMETER, "raw-token");

        OAuth2AuthorizationRequest resolved = resolver.resolve(request);

        assertEquals("raw-token", resolved.getAttribute(InvitationOAuth.PARAMETER));
        assertEquals("/invitations/accept?token=raw", resolved.getAttribute(SocialReturnPath.ATTRIBUTE));
        assertEquals(AUTHORIZATION_URI, resolved.getAuthorizationRequestUri());
    }

    @Test
    void memberResolverStoresTheSessionUserForAnAccountLink() {
        OAuth2AuthorizationRequest original = authorizationRequest();
        CurrentSessionUser session = mock(CurrentSessionUser.class);
        when(session.id(any())).thenReturn(Optional.of(UUID.fromString("00000000-0000-0000-0000-0000000000bb")));
        ReturnToAuthorizationRequestResolver resolver =
                new ReturnToAuthorizationRequestResolver(delegate(original), true, session);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter(AccountLinkOAuth.PARAMETER, "1");
        request.setParameter(SocialReturnPath.ATTRIBUTE, "/my/settings?linked=google");

        OAuth2AuthorizationRequest resolved = resolver.resolve(request);

        assertEquals("1", resolved.getAttribute(AccountLinkOAuth.PARAMETER));
        assertEquals("00000000-0000-0000-0000-0000000000bb", resolved.getAttribute(AccountLinkOAuth.USER));
        assertEquals("/my/settings?linked=google", resolved.getAttribute(SocialReturnPath.ATTRIBUTE));
        assertEquals(AUTHORIZATION_URI, resolved.getAuthorizationRequestUri());
    }

    @Test
    void accountLinkWithoutASessionStillMarksTheRequest() {
        OAuth2AuthorizationRequest original = authorizationRequest();
        CurrentSessionUser session = mock(CurrentSessionUser.class);
        when(session.id(any())).thenReturn(Optional.empty());
        ReturnToAuthorizationRequestResolver resolver =
                new ReturnToAuthorizationRequestResolver(delegate(original), true, session);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter(AccountLinkOAuth.PARAMETER, "1");

        OAuth2AuthorizationRequest resolved = resolver.resolve(request);

        assertEquals("1", resolved.getAttribute(AccountLinkOAuth.PARAMETER));
        assertEquals("", resolved.getAttribute(AccountLinkOAuth.USER));
        assertEquals(AUTHORIZATION_URI, resolved.getAuthorizationRequestUri());
    }

    @Test
    void platformResolverDoesNotAttachAnAccountLink() {
        OAuth2AuthorizationRequest original = authorizationRequest();
        ReturnToAuthorizationRequestResolver resolver =
                new ReturnToAuthorizationRequestResolver(delegate(original), false);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter(AccountLinkOAuth.PARAMETER, "1");
        request.setParameter(SocialReturnPath.ATTRIBUTE, "/hq");

        OAuth2AuthorizationRequest resolved = resolver.resolve(request);

        assertNull(resolved.getAttribute(AccountLinkOAuth.PARAMETER));
        assertNull(resolved.getAttribute(AccountLinkOAuth.USER));
        assertEquals("/hq", resolved.getAttribute(SocialReturnPath.ATTRIBUTE));
    }

    private static OAuth2AuthorizationRequest authorizationRequest() {
        return OAuth2AuthorizationRequest.authorizationCode()
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .clientId("google-client")
                .redirectUri("http://localhost:8081/user-service/user/oauth2/code/google")
                .state("state-1")
                .additionalParameters(Map.of(PkceParameterNames.CODE_CHALLENGE, "challenge"))
                .attributes(Map.of(
                        OAuth2ParameterNames.REGISTRATION_ID, "google",
                        PkceParameterNames.CODE_VERIFIER, "verifier"
                ))
                .authorizationRequestUri(AUTHORIZATION_URI)
                .build();
    }

    private static OAuth2AuthorizationRequestResolver delegate(OAuth2AuthorizationRequest authorizationRequest) {
        return new OAuth2AuthorizationRequestResolver() {
            @Override
            public OAuth2AuthorizationRequest resolve(jakarta.servlet.http.HttpServletRequest request) {
                return authorizationRequest;
            }

            @Override
            public OAuth2AuthorizationRequest resolve(
                    jakarta.servlet.http.HttpServletRequest request,
                    String clientRegistrationId
            ) {
                return authorizationRequest;
            }
        };
    }
}

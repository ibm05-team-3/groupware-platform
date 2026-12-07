package com.goodlifecoder.groupware.security.handler;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.goodlifecoder.groupware.common.config.AppProperties;
import com.goodlifecoder.groupware.security.oauth.SocialReturnPath;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;

class SocialFailureHandlerTest {

    private final SocialFailureHandler handler = new SocialFailureHandler(
            new AppProperties(new AppProperties.TenantWeb("https://app.example"), null)
    );

    @Test
    void invitationFailureReturnsToTheAcceptPath() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(SocialReturnPath.ATTRIBUTE, "/invitations/accept?token=abc");
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.onAuthenticationFailure(
                request,
                response,
                new OAuth2AuthenticationException("초대 토큰이 없거나 이미 수락한 초대입니다.")
        );

        assertEquals(
                "https://app.example/invitations/accept?token=abc&social_error=invalid_invitation",
                response.getRedirectedUrl()
        );
    }

    @Test
    void missingReturnPathUsesTheFrontendOrigin() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.onAuthenticationFailure(
                new MockHttpServletRequest(),
                response,
                new OAuth2AuthenticationException("access_denied")
        );

        assertEquals("https://app.example?social_error=social_cancelled", response.getRedirectedUrl());
    }

    @Test
    void missingLinkSessionUsesTheLinkSessionCode() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(SocialReturnPath.ATTRIBUTE, "/my/settings?linked=google");
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.onAuthenticationFailure(
                request,
                response,
                new OAuth2AuthenticationException("로그인 세션이 없습니다.")
        );

        assertEquals(
                "https://app.example/my/settings?linked=google&social_error=link_session",
                response.getRedirectedUrl()
        );
    }

    @Test
    void unknownFailureUsesAGenericCode() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.onAuthenticationFailure(
                new MockHttpServletRequest(),
                response,
                new AuthenticationServiceException("database")
        );

        assertEquals("https://app.example?social_error=social_failed", response.getRedirectedUrl());
    }
}

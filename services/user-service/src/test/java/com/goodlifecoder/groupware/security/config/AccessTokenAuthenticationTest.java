package com.goodlifecoder.groupware.security.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.goodlifecoder.groupware.security.filter.SessionCookieAuthenticationFilter;
import com.goodlifecoder.groupware.security.jwt.AccessTokenClaims;
import com.goodlifecoder.groupware.security.jwt.AccessTokenProvider;
import com.goodlifecoder.groupware.security.jwt.TokenContext;
import jakarta.servlet.FilterChain;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

class AccessTokenAuthenticationTest {

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void bearerTokenAuthenticatesWithoutASessionCookie() throws Exception {
        AccessTokenProvider provider = provider(ecKey());
        String token = provider.issueAccessToken(
                "user",
                new AccessTokenClaims(TokenContext.PLATFORM, List.of("user:listMembers"), null));
        BearerTokenAuthenticationFilter filter = bearerFilter(provider);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal/user/memberships/1");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication().isAuthenticated()).isTrue();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting(authority -> authority.getAuthority())
                .contains(SessionCookieAuthenticationFilter.PLATFORM_AUTHORITY);
        verify(chain).doFilter(eq(request), any());
    }

    @Test
    void tenantTokenHasNoPlatformAuthority() throws Exception {
        AccessTokenProvider provider = provider(ecKey());
        String token = provider.issueAccessToken(
                "user",
                new AccessTokenClaims(TokenContext.TENANT, List.of("user:getTenantMembership"), java.util.UUID.randomUUID()));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);

        bearerFilter(provider).doFilter(request, new MockHttpServletResponse(), mock(FilterChain.class));

        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting(authority -> authority.getAuthority())
                .doesNotContain(SessionCookieAuthenticationFilter.PLATFORM_AUTHORITY);
    }

    @Test
    void unreadableBearerIsUnauthorized() throws Exception {
        AccessTokenProvider provider = provider(ecKey());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer not-a-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        bearerFilter(provider).doFilter(request, response, mock(FilterChain.class));

        assertThat(response.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    private static BearerTokenAuthenticationFilter bearerFilter(AccessTokenProvider provider) {
        JwtAuthenticationProvider authenticationProvider = new JwtAuthenticationProvider(provider.accessTokenDecoder());
        authenticationProvider.setJwtAuthenticationConverter(SecurityConfig.accessTokenAuthenticationConverter());
        BearerTokenAuthenticationFilter filter =
                new BearerTokenAuthenticationFilter(new ProviderManager(authenticationProvider));
        filter.setAuthenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED));
        return filter;
    }

    private static AccessTokenProvider provider(KeyPair pair) throws Exception {
        AccessTokenProvider provider = new AccessTokenProvider(new AuthProperties(
                pem("PUBLIC KEY", pair.getPublic().getEncoded()),
                pem("PRIVATE KEY", pair.getPrivate().getEncoded()),
                "test-key",
                "user-service",
                Duration.ofMinutes(10),
                Duration.ofDays(14),
                Duration.ofSeconds(30)));
        provider.init();
        return provider;
    }

    private static KeyPair ecKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }

    private static String pem(String type, byte[] encoded) {
        String body = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(encoded);
        return "-----BEGIN " + type + "-----\n" + body + "\n-----END " + type + "-----\n";
    }
}

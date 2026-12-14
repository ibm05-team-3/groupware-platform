package com.goodlifecoder.groupware.hr.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Authorization: Bearer 토큰을 검증해 요청에 넣는다. TenantFilter 보다 먼저 실행 (테넌트를 토큰에서 꺼내므로).
 * Authorization 헤더가 없으면 그냥 통과 → 권한 검사(PermissionInterceptor)에서 401 (로컬 고정 테넌트일 때만 통과).
 * 헤더가 있는데 Bearer 가 아니거나 검증에 실패하면 여기서 바로 401 (필터라 GlobalExceptionHandler 를 거치지 않으므로 ProblemDetail 을 직접 쓴다).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@RequiredArgsConstructor
public class AccessTokenFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AccessTokenVerifier verifier;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null) { // 헤더가 있는데 형식이 틀리면 "토큰 없음"으로 넘기지 않고 401 (로컬 고정 테넌트로 새지 않게)
            try {
                if (!header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
                    throw new InvalidAccessTokenException("Authorization 헤더는 Bearer 토큰이어야 합니다.");
                }
                request.setAttribute(AccessToken.REQUEST_ATTRIBUTE, verifier.verify(header.substring(BEARER.length()).trim()));
            } catch (InvalidAccessTokenException e) {
                ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
                response.setStatus(HttpStatus.UNAUTHORIZED.value());
                response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\""); // RFC 6750: 클라이언트가 토큰 재발급을 판단
                response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                response.getOutputStream().write(JSON.writeValueAsString(problem).getBytes(StandardCharsets.UTF_8));
                return;
            }
        }
        chain.doFilter(request, response);
    }
}

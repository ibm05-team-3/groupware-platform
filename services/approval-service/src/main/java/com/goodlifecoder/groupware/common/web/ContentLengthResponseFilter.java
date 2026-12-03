package com.goodlifecoder.groupware.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;

/**
 * 응답 본문을 버퍼에 모은 뒤 Content-Length 헤더를 붙여 API Gateway로 전송한다.
 * Content-Length 없는 청크 응답은 WebFlux 게이트웨이 프록시에서 종료되지 않는 문제가 있어
 * user-service와 동일한 필터를 적용한다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ContentLengthResponseFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        ContentCachingResponseWrapper wrapper = new ContentCachingResponseWrapper(response);
        chain.doFilter(request, wrapper);
        wrapper.copyBodyToResponse();
    }
}
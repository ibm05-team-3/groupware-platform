package com.goodlifecoder.groupware.hr.common.tenant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * 모든 요청의 맨 앞에서 실행되는 필터.
 *  1) TenantResolver 로 테넌트를 알아내서 TenantContext 에 넣고
 *  2) 컨트롤러·서비스가 일을 하게 한 뒤
 *  3) 요청이 끝나면 반드시 지운다 (스레드가 재사용되므로 안 지우면 다음 요청에 다른 회사 값이 남음)
 *
 * 팀 규칙의 "테넌트 컨텍스트 미들웨어"에 해당.
 * 리졸버가 하나도 없으면(운영에서 고정값을 뺀 경우 등) 테넌트가 비어 있게 되고,
 * 데이터에 접근하는 순간 MissingTenantException(401) 이 난다.
 */
@Component
@RequiredArgsConstructor
public class TenantFilter extends OncePerRequestFilter {

    private final List<TenantResolver> tenantResolvers;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        try {
            tenantResolvers.stream()
                    .map(resolver -> resolver.resolve(request))
                    .flatMap(java.util.Optional::stream)
                    .findFirst()
                    .ifPresent(TenantContext::set);
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }
}

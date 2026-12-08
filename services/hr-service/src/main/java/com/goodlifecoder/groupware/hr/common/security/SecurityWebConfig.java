package com.goodlifecoder.groupware.hr.common.security;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class SecurityWebConfig implements WebMvcConfigurer {

    private final PermissionInterceptor permissionInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 모든 경로에 건다: 경로 목록으로 고르면 목록 밖에 새 컨트롤러를 만들 때 권한 검사가 빠진다.
        // /error 는 스프링 기본 오류 응답(권한 표시가 없어 토큰이 있으면 403 으로 바뀌어 버림)이라 뺀다.
        // health·prometheus 는 모니터링 수집용이라 토큰 없이 연다. 그 외 액추에이터는 여기 없어서 막힌다.
        registry.addInterceptor(permissionInterceptor).addPathPatterns("/**").excludePathPatterns(
                "/error",
                "/actuator/health",
                "/actuator/health/**",
                "/actuator/prometheus");
    }
}

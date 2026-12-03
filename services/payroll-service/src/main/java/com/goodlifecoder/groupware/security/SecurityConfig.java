package com.goodlifecoder.groupware.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * [클래스] SecurityConfig — 급여 서비스에서 JWT를 다시 검증하고 경로·메서드 권한을 검사한다. 호출: HTTP 요청 → Spring Security →
 * JwtDecoder → TenantJwtAuthenticationConverter → MVC. Gateway의 검사와 별도로 동작하며 세션을 만들지 않는다. 필터 실패는
 * SecurityProblemHandler로 보낸다.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
public class SecurityConfig {

  /**
   * Spring → 보안 필터 체인 생성. health·prometheus는 공개, /platform/**는 본사만, 나머지는 tenant만. 입력 JWT의 서명·발급자·만료
   * 검증 → 컨텍스트 변환 → 경로 인가 → @PreAuthorize 순서다. 무토큰·불량 토큰은 401, 인증 후 범위·권한 부족은 403 ProblemDetail이다.
   */
  @Bean
  SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      TenantJwtAuthenticationConverter converter,
      SecurityProblemHandler problems)
      throws Exception {
    // 1) 쿠키를 읽지 않는 Bearer 서비스: 상태 없는 인증을 구성한다.
    http.csrf(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // 2) 토큰의 context를 경로와 대조: 회사 밖 토큰은 급여 데이터에 진입할 수 없다.
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers(
                        "/actuator/health", "/actuator/health/**", "/actuator/prometheus")
                    .permitAll()
                    .requestMatchers("/platform/payroll/**")
                    .hasAuthority("CONTEXT_platform")
                    .requestMatchers("/payroll/**")
                    .hasAuthority("CONTEXT_tenant")
                    .anyRequest()
                    .denyAll())
        .exceptionHandling(
            errors -> errors.authenticationEntryPoint(problems).accessDeniedHandler(problems))
        // 3) 직접 호출도 동일한 Decoder와 클레임 변환기를 거쳐야 한다.
        .oauth2ResourceServer(
            resource ->
                resource
                    .authenticationEntryPoint(problems)
                    .accessDeniedHandler(problems)
                    .jwt(jwt -> jwt.jwtAuthenticationConverter(converter)));
    return http.build();
  }
}

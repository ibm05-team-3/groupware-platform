package com.goodlifecoder.groupware.common.config;

import com.goodlifecoder.groupware.security.TenantAuthenticationToken;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.client.RestClient;

/**
 * [클래스] RestClientConfig — 향후 @HttpExchange 연동에 사용할 Eureka 기반 RestClient 설정.
 * 호출: 외부 서비스 어댑터 → serviceRestClientBuilder → Eureka 서비스 이름의 HTTP 대상.
 * 사용자 JWT를 그대로 전달하고 연결·읽기를 각각 3초로 제한한다. 실패는 GlobalExceptionHandler가 503으로 변환한다.
 */
@Configuration(proxyBeanMethods = false)
public class RestClientConfig {

    /**
     * Eureka 등 실제 호스트 호출 → 일반 Builder. localhost를 서비스 이름으로 조회하지 않도록
     * 기본 주입 대상을 명시한다. 연결·읽기 제한은 각각 3초다.
     */
    @Bean
    @Primary
    RestClient.Builder restClientBuilder() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(3));
        return RestClient.builder().requestFactory(factory);
    }

    /**
     * Spring → 로드밸런싱 Builder 등록. 어댑터는 주입받은 Builder를 clone 후 baseUrl을 설정한다.
     * 원본 Authorization을 현재 인증 JWT에서 꺼내며 별도 토큰을 발급하지 않는다.
     */
    @Bean
    @LoadBalanced
    RestClient.Builder serviceRestClientBuilder(@Qualifier("restClientBuilder") RestClient.Builder builder) {
        // 1) 일반 Builder를 복제해 서비스 이름 호출에만 로드밸런싱·JWT 전달을 적용한다.
        return builder.clone()
                .requestInterceptor((request, body, execution) -> {
                    // 2) 검증을 마친 원본 JWT만 전달: 요청 바디의 사용자·권한은 읽지 않는다.
                    var authentication = SecurityContextHolder.getContext().getAuthentication();
                    if (authentication instanceof TenantAuthenticationToken token && token.isAuthenticated()) {
                        request.getHeaders().set(HttpHeaders.AUTHORIZATION, "Bearer " + token.getToken().getTokenValue());
                    }
                    return execution.execute(request, body);
                });
    }
}

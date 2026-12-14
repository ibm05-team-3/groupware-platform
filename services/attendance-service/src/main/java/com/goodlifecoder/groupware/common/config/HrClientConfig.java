package com.goodlifecoder.groupware.common.config;

import com.goodlifecoder.groupware.common.client.HrClient;
import org.springframework.boot.restclient.autoconfigure.RestClientBuilderConfigurer;
import org.springframework.cloud.client.loadbalancer.LoadBalancerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/**
 * hr-service 로 가는 클라이언트. 주소는 Eureka 이름이고 게이트웨이가 아니다.
 * RestClient.Builder 를 빈으로 두면 유레카 등록이 그 빌더를 써서 순환 참조가 난다 (팀 PR #31 방식).
 */
@Configuration
public class HrClientConfig {

    @Bean
    HrClient hrClient(RestClientBuilderConfigurer configurer, LoadBalancerInterceptor interceptor) {
        RestClient client = configurer.configure(RestClient.builder())
                .baseUrl("http://hr-service")
                .requestInterceptor(interceptor)
                .requestInterceptor((req, body, ex) -> { // 받은 토큰을 그대로 넘긴다 (서비스 공통 규칙 3)
                    req.getHeaders().setBearerAuth(
                            (String) SecurityContextHolder.getContext().getAuthentication().getCredentials());
                    return ex.execute(req, body);
                })
                .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client)).build()
                .createClient(HrClient.class);
    }
}

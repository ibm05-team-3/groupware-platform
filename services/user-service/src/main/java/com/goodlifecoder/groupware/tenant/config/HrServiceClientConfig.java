package com.goodlifecoder.groupware.tenant.config;

import org.springframework.boot.restclient.autoconfigure.RestClientBuilderConfigurer;
import org.springframework.cloud.client.loadbalancer.LoadBalancerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * hr-service 로 가는 클라이언트. 주소는 Eureka 이름이고 게이트웨이가 아니다.
 * RestClient.Builder 를 빈으로 두면 유레카 등록이 그 빌더를 써서 순환 참조가 난다.
 */
@Configuration
public class HrServiceClientConfig {

    /** PUT http://hr-service/internal/hr/employees/{id}/user-id 에 쓴다. 로드밸런서는 이 클라이언트에만 붙인다. */
    @Bean
    RestClient hrServiceRestClient(RestClientBuilderConfigurer configurer, LoadBalancerInterceptor interceptor) {
        return configurer.configure(RestClient.builder())
                .baseUrl("http://hr-service")
                .requestInterceptor(interceptor)
                .build();
    }
}

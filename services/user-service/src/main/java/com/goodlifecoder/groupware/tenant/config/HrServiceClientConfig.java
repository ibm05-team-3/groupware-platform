package com.goodlifecoder.groupware.tenant.config;

import org.springframework.boot.restclient.autoconfigure.RestClientBuilderConfigurer;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * hr-service 로 가는 클라이언트. 주소는 Eureka 이름이고 게이트웨이가 아니다.
 */
@Configuration
public class HrServiceClientConfig {

    /** 로드밸런스가 붙는 빌더. */
    @Bean
    @LoadBalanced
    RestClient.Builder hrServiceRestClientBuilder(RestClientBuilderConfigurer configurer) {
        return configurer.configure(RestClient.builder());
    }

    /** PUT http://hr-service/internal/employees/{id}/user-id 에 쓴다. */
    @Bean
    RestClient hrServiceRestClient(@LoadBalanced RestClient.Builder hrServiceRestClientBuilder) {
        return hrServiceRestClientBuilder.baseUrl("http://hr-service").build();
    }
}

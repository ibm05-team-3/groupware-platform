package com.goodlifecoder.groupware.common.config;

import com.goodlifecoder.groupware.common.client.UserClient;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

@Configuration
public class UserClientConfig {

    @Bean
    @LoadBalanced // http://user-service 를 Eureka에서 찾는다
    RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    UserClient userClient(@LoadBalanced RestClient.Builder builder) {
        RestClient client = builder.baseUrl("http://user-service")
                .requestInterceptor((req, body, ex) -> { // 받은 토큰을 그대로 넘긴다 (서비스 공통 규칙 3)
                    req.getHeaders().setBearerAuth(
                            (String) SecurityContextHolder.getContext().getAuthentication().getCredentials());
                    return ex.execute(req, body);
                })
                .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client)).build()
                .createClient(UserClient.class);
    }
}

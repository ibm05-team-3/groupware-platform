package com.goodlifecoder.groupware.common.config;
import org.springframework.context.annotation.Primary;
import com.goodlifecoder.groupware.common.client.HrClient;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

@Configuration
public class HrClientConfig {


    @Bean
    @Primary // 기본빌더 : eureka 등록용 (주소 그대로 보냄)
    RestClient.Builder restClientBuilder(){
        return RestClient.builder();
    }
    @Bean
    @LoadBalanced //
    RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder();
    }



    @Bean
    HrClient userClient(@LoadBalanced RestClient.Builder builder) {
        RestClient client = builder.baseUrl("http://hr-service")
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

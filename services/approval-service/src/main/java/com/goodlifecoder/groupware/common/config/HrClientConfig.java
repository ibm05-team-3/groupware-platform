package com.goodlifecoder.groupware.common.config;

import com.goodlifecoder.groupware.common.client.hr.HrEmployeeApi;
import org.springframework.boot.restclient.autoconfigure.RestClientBuilderConfigurer;
import org.springframework.cloud.client.loadbalancer.LoadBalancerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/**
 * hr-service 로 가는 클라이언트. 주소는 Eureka 이름이고 게이트웨이가 아니다. (서비스 공통 규칙 3)
 * RestClient.Builder 를 빈으로 두면 유레카 등록이 그 빌더를 써서 순환 참조가 나므로 configurer 로 직접 만든다.
 * 토큰은 호출마다 HrEmployeeApi 의 Authorization 인자로 받은 값을 그대로 넘긴다.
 */
@Configuration
public class HrClientConfig {

    @Bean
    HrEmployeeApi hrEmployeeApi(RestClientBuilderConfigurer configurer, LoadBalancerInterceptor interceptor) {
        RestClient client = configurer.configure(RestClient.builder())
                .baseUrl("http://hr-service")
                .requestInterceptor(interceptor)
                .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client)).build()
                .createClient(HrEmployeeApi.class);
    }
}

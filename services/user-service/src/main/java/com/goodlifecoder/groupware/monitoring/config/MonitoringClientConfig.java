package com.goodlifecoder.groupware.monitoring.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Prometheus HTTP 클라이언트. 로드밸런서를 붙이지 않는다.
 * RestClient.Builder 를 빈으로 두면 유레카 등록이 그 빌더를 써서 순환 참조가 난다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
@Configuration
public class MonitoringClientConfig {

    /** 연결 2초, 읽기 3초. 15초 새로고침이 끊긴 Prometheus 에 쌓이지 않게 한다. */
    @Bean
    RestClient prometheusRestClient(MonitoringProperties properties) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(3));
        return RestClient.builder()
                .baseUrl(properties.prometheusUrl())
                .requestFactory(factory)
                .build();
    }
}

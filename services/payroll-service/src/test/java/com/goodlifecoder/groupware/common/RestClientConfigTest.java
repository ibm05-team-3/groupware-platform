package com.goodlifecoder.groupware.common;

import com.goodlifecoder.groupware.common.config.RestClientConfig;
import com.goodlifecoder.groupware.security.TenantJwtAuthenticationConverter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 일반 호스트 Builder 선택과 사용자 Authorization 전달을 실제 HTTP 요청 구성에서 검증한다. */
class RestClientConfigTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(RestClientConfig.class);

    /** 테스트 요청의 인증 정보가 다음 요청으로 넘어가지 않도록 정리한다. */
    @AfterEach
    void clearAuthentication() { SecurityContextHolder.clearContext(); }

    @Test
    void defaultBuilderIsNotTheLoadBalancedServiceBuilder() {
        runner.run(context -> assertThat(context.getBean(RestClient.Builder.class))
                .isSameAs(context.getBean("restClientBuilder"))
                .isNotSameAs(context.getBean("serviceRestClientBuilder")));
    }

    @Test
    void serviceClientForwardsTheOriginalToken() {
        Instant now = Instant.now();
        var jwt = Jwt.withTokenValue("original-user-jwt").header("alg", "ES256")
                .subject("member-1").issuedAt(now).expiresAt(now.plusSeconds(60))
                .claim("context", "tenant").claim("tenant_id", "11111111-1111-1111-1111-111111111111")
                .claim("permissions", List.of("payroll:readElements")).build();
        SecurityContextHolder.getContext().setAuthentication(new TenantJwtAuthenticationConverter().convert(jwt));
        runner.run(context -> {
            var builder = context.getBean("serviceRestClientBuilder", RestClient.Builder.class).clone();
            var server = MockRestServiceServer.bindTo(builder).build();
            server.expect(requestTo("http://employee-service/employees")).andExpect(method(HttpMethod.GET))
                    .andExpect(header("Authorization", "Bearer original-user-jwt")).andRespond(withSuccess());
            builder.build().get().uri("http://employee-service/employees").retrieve().toBodilessEntity();
            server.verify();
        });
    }

    @Test
    void infrastructureClientDoesNotForwardTheUserToken() {
        runner.run(context -> {
            var builder = context.getBean(RestClient.Builder.class).clone();
            var server = MockRestServiceServer.bindTo(builder).build();
            server.expect(requestTo("http://localhost:8761/eureka/apps"))
                    .andExpect(headerDoesNotExist("Authorization")).andRespond(withSuccess());
            builder.build().get().uri("http://localhost:8761/eureka/apps").retrieve().toBodilessEntity();
            server.verify();
        });
    }
}

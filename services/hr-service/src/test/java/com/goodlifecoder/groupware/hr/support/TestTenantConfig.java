package com.goodlifecoder.groupware.hr.support;

import com.goodlifecoder.groupware.hr.common.security.CurrentUserResolver;
import com.goodlifecoder.groupware.hr.common.tenant.TenantResolver;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import java.util.Optional;
import java.util.UUID;

/**
 * 테스트 전용 테넌트 리졸버. 테스트 코드(src/test)에만 있고 운영 코드에는 없다.
 *
 * 운영의 FixedTenantResolver 는 항상 같은 테넌트라 "A 회사 데이터를 B 회사가 못 본다" 를 검증할 수 없다.
 * 그래서 테스트에서만 헤더로 테넌트를 바꿔 끼운다. (운영에서 클라이언트 헤더를 믿으면 안 되는 이유가
 * 바로 이것 — 헤더만 바꾸면 다른 회사가 되기 때문)
 *
 * @Order 가장 높음 → TenantFilter 가 이 리졸버를 FixedTenantResolver 보다 먼저 쓴다.
 * 헤더가 없으면 비어 있는 값을 돌려줘 고정 테넌트로 넘어간다.
 */
@TestConfiguration
public class TestTenantConfig {

    public static final String TENANT_HEADER = "X-Test-Tenant-Id";

    /** 로그인 회원 id(토큰 sub)도 같은 이유로 테스트에서만 헤더로 넣는다 */
    public static final String USER_HEADER = "X-Test-User-Id";

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    TenantResolver testHeaderTenantResolver() {
        return request -> Optional.ofNullable(request.getHeader(TENANT_HEADER)).map(UUID::fromString);
    }

    @Bean
    CurrentUserResolver testHeaderUserResolver() {
        return request -> Optional.ofNullable(request.getHeader(USER_HEADER)).map(UUID::fromString);
    }
}

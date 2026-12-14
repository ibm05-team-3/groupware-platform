package com.goodlifecoder.groupware.hr.common.security;

import com.goodlifecoder.groupware.hr.common.tenant.TenantResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

import java.util.Optional;

/**
 * 검증된 토큰에서 테넌트(tenant_id)·회원 id(sub)를 꺼낸다.
 * @Order(0): 로컬 고정 테넌트(FixedTenantResolver, 순서 지정 없음 = 가장 뒤)보다 먼저 → 토큰이 있으면 항상 토큰 값을 쓴다.
 */
@Configuration
public class AccessTokenResolvers {

    @Bean
    @Order(0)
    TenantResolver accessTokenTenantResolver() {
        return request -> Optional.ofNullable(AccessToken.from(request)).map(AccessToken::tenantId);
    }

    @Bean
    @Order(0)
    CurrentUserResolver accessTokenUserResolver() {
        return request -> Optional.ofNullable(AccessToken.from(request)).map(AccessToken::userId);
    }
}

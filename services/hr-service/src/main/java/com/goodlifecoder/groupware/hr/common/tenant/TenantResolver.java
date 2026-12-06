package com.goodlifecoder.groupware.hr.common.tenant;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Optional;
import java.util.UUID;

/**
 * 요청에서 테넌트 ID 를 알아내는 방법.
 *
 * 1순위: 검증된 액세스 토큰의 tenant_id (AccessTokenResolvers)
 * 토큰이 없을 때만: FixedTenantResolver (로컬 개발용 고정값, hr.tenant.fixed-id 가 있을 때만)
 * → 부서·직원 코드는 어디서 왔는지 몰라도 된다
 */
public interface TenantResolver {
    Optional<UUID> resolve(HttpServletRequest request);
}

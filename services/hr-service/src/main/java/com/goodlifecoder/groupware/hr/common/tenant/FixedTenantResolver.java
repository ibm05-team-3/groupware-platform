package com.goodlifecoder.groupware.hr.common.tenant;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * 로그인(JWT)이 나오기 전까지 쓰는 임시 구현 (팀장 승인).
 * 모든 요청을 application.yml 의 hr.tenant.fixed-id 회사 요청으로 간주한다.
 *
 * 설정값이 있을 때만 빈으로 등록됨 → 운영 설정에서 값을 빼면 자동으로 꺼짐.
 * 클라이언트가 보낸 값은 전혀 사용하지 않는다 (팀 규칙: 클라이언트 tenant_id 신뢰 금지).
 */
@Component
@ConditionalOnProperty(name = "hr.tenant.fixed-id")
public class FixedTenantResolver implements TenantResolver {

    private final UUID fixedTenantId;

    public FixedTenantResolver(@Value("${hr.tenant.fixed-id}") String fixedTenantId) {
        this.fixedTenantId = UUID.fromString(fixedTenantId);
    }

    @Override
    public Optional<UUID> resolve(HttpServletRequest request) {
        return Optional.of(fixedTenantId);
    }
}

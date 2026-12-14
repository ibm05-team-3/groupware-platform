package com.goodlifecoder.groupware.security;

import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * [클래스] TenantAuthenticationToken — 원본 JWT와 불변 TenantContext를 함께 보관한다. 호출:
 * TenantJwtAuthenticationConverter → SecurityContext → 경로 인가·메서드 인가. JwtAuthenticationToken을 유지해 향후
 * 서비스 간 호출에서 원본 Bearer를 그대로 전달할 수 있다.
 */
public final class TenantAuthenticationToken extends JwtAuthenticationToken {
  private final TenantContext tenant;

  /** 변환된 컨텍스트의 접근 범위만 경로 인가용 authority로 전달한다. 권한 목록은 perm이 검사한다. */
  public TenantAuthenticationToken(Jwt jwt, TenantContext tenant) {
    super(
        jwt,
        List.of(
            new SimpleGrantedAuthority(
                "CONTEXT_"
                    + ("tenant".equals(tenant.context()) && tenant.tenantId() == null
                        ? "missing_tenant"
                        : tenant.context()))),
        tenant.userId());
    this.tenant = tenant;
  }

  /** Spring Security와 서비스가 principal을 읽으면 JWT에서 변환한 컨텍스트를 반환한다. */
  @Override
  public TenantContext getPrincipal() {
    return tenant;
  }
}

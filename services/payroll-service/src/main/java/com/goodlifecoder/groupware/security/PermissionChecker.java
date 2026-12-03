package com.goodlifecoder.groupware.security;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * [클래스] PermissionChecker — @PreAuthorize("@perm.has('payroll:readElements')")의 권한 검사 도구. 호출하는 쪽:
 * Spring 메서드 인가 / 호출하는 대상: 현재 TenantContext.permissions. user-service 재조회 없이 JWT 권한만 검사하며
 * payroll:*는 payroll 서비스 안에서만 통한다.
 */
@Component("perm")
public class PermissionChecker {

  /** 요청 권한 → 현재 JWT의 정확한 권한 또는 payroll:* 검사 → boolean. 인증·범위가 없으면 false. */
  public boolean has(String permission) {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (permission == null
        || !permission.matches("payroll:[A-Za-z][A-Za-z0-9]*")
        || authentication == null
        || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof TenantContext tenant)
        || !("tenant".equals(tenant.context()) || "platform".equals(tenant.context()))) {
      return false;
    }
    return (!"tenant".equals(tenant.context()) || tenant.tenantId() != null)
        && (tenant.permissions().contains(permission)
            || tenant.permissions().contains("payroll:*"));
  }
}

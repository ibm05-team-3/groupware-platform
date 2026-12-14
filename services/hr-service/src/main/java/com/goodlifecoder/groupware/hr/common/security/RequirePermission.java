package com.goodlifecoder.groupware.hr.common.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * API 권한 표시. 팀 규칙: 서비스명:API명 (camelCase)  예) @RequirePermission("hr:createDepartment")
 *
 * PermissionInterceptor 가 토큰의 permissions 와 비교한다 ("hr:*" 와일드카드 포함).
 * 이 표시가 없는 API 는 토큰이 있어도 막힌다 → 새 API 에는 반드시 붙일 것.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequirePermission {
    String value();
}

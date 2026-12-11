package com.goodlifecoder.groupware.messenger.service;

import com.goodlifecoder.groupware.common.client.hr.EmployeeDirectoryClient;
import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import com.goodlifecoder.groupware.messenger.config.MessengerProperties;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 토큰 → 직원(employeeId, 이름) 변환.
 * 메시지를 보낼 때마다 hr-service 를 부르지 않도록 짧게 캐시한다.
 * 캐시 키에 tenantId 를 넣는다. (서비스 공통 규칙 7: tenant:{tenant_id}:user:{user_id})
 */
@Component
public class MessengerIdentityResolver {

    private static final int MAX_ENTRIES = 10_000;

    private record Cached(MessengerIdentity identity, long expiresAtNanos) {
    }

    private final EmployeeDirectoryClient employeeClient;
    private final long ttlNanos;
    private final ConcurrentHashMap<String, Cached> cache = new ConcurrentHashMap<>();

    public MessengerIdentityResolver(EmployeeDirectoryClient employeeClient, MessengerProperties properties) {
        this.employeeClient = employeeClient;
        this.ttlNanos = properties.identityCacheTtl().toNanos();
    }

    public MessengerIdentity resolve(Principal principal) {
        String key = "tenant:" + principal.tenantId() + ":user:" + principal.userId();
        long now = System.nanoTime();
        Cached cached = cache.get(key);
        if (cached != null && now - cached.expiresAtNanos() < 0) {
            return cached.identity();
        }

        // 연결된 직원이 없으면 EmployeeDirectoryClient 가 403/404 비즈니스 예외를 던진다.
        EmployeeInfo me = employeeClient.getMe(principal);
        MessengerIdentity identity = new MessengerIdentity(
                principal.tenantId(), principal.userId(), me.employeeId(), me.name(), me.departmentName());

        if (cache.size() >= MAX_ENTRIES) {
            cache.clear();
        }
        cache.put(key, new Cached(identity, now + ttlNanos));
        return identity;
    }
}

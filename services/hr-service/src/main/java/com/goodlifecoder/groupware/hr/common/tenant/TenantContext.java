package com.goodlifecoder.groupware.hr.common.tenant;

import java.util.UUID;

/**
 * 지금 처리 중인 요청이 "어느 회사(테넌트)" 것인지 담아두는 곳.
 *
 * 요청 하나 = 스레드 하나 이므로 ThreadLocal 에 넣어두면
 * Service 어디서든 TenantContext.getTenantId() 로 꺼낼 수 있다.
 * (메서드 파라미터로 tenantId 를 계속 넘기지 않아도 됨)
 *
 * 값을 넣고 지우는 건 TenantFilter 만 한다. 다른 코드는 읽기만 한다.
 */
public final class TenantContext {

    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private TenantContext() {}

    static void set(UUID tenantId) {
        CURRENT.set(tenantId);
    }

    static void clear() {
        CURRENT.remove();
    }

    /**
     * HTTP 요청 밖(배치, 로컬 샘플 데이터)에서 특정 테넌트로 작업할 때.
     * 팀 규칙 "배치도 tenant_id 를 파라미터로 받아 그 안에서만 동작" 을 지키는 통로.
     * 작업이 끝나면(예외가 나도) 원래 값으로 되돌린다.
     */
    public static void runAs(UUID tenantId, Runnable task) {
        UUID previous = CURRENT.get();
        CURRENT.set(tenantId);
        try {
            task.run();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    /** 현재 요청의 테넌트. 없으면 예외 → 테넌트 없이 데이터에 접근하는 실수를 막음 */
    public static UUID getTenantId() {
        UUID tenantId = CURRENT.get();
        if (tenantId == null) {
            throw new MissingTenantException();
        }
        return tenantId;
    }
}

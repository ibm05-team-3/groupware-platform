package com.goodlifecoder.groupware.approval.client;

import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * hr-service 직원 조회 내부 API 확정 전까지 로컬 단독 실행·테스트를 위해 사용하는 임시 구현체.
 * hr-service API 경로가 확정되면 이 클래스를 삭제하고 RestClient(@HttpExchange) 구현체로 교체한다.
 */
@Component
public class LocalEmployeeDirectoryClient implements EmployeeDirectoryClient {

    /**
     * JWT의 userId(UUID)에서 일관된 양수 employeeId를 도출해 반환한다.
     * 서로 다른 테스트 계정으로 로그인하면 서로 다른 employeeId로 구분된다.
     */
    @Override
    public EmployeeInfo getMe(Principal principal) {
        long derivedId = Math.floorMod(principal.userId().getLeastSignificantBits(), 100_000L) + 1L;
        return new EmployeeInfo(derivedId, "테스트직원-" + derivedId, "임시부서", "사원");
    }

    /** 요청된 모든 양수 ID에 대해 임시 직원 정보를 구성해 반환한다. */
    @Override
    public Map<Long, EmployeeInfo> getByIds(Principal principal, Collection<Long> employeeIds) {
        Map<Long, EmployeeInfo> result = new LinkedHashMap<>();
        if (employeeIds == null || employeeIds.isEmpty()) {
            return result;
        }
        for (Long id : employeeIds) {
            if (id != null && id > 0) {
                result.putIfAbsent(id, new EmployeeInfo(id, "테스트직원-" + id, "임시부서", "직위"));
            }
        }
        return result;
    }
}
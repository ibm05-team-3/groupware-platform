package com.goodlifecoder.groupware.common.client.hr;

import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;

import java.util.Collection;
import java.util.Map;

/**
 * hr-service의 직원 정보를 조회하기 위한 클라이언트 인터페이스.
 * docs/서비스-공통-규칙.md에 따라 실제 연동 시 principal.rawBearerToken()을
 * Authorization 헤더로 그대로 전달한다.
 */
public interface EmployeeDirectoryClient {

    /**
     * 현재 로그인한 계정에 연결된 본인 직원 정보를 조회한다.
     * 계정에 아직 직원이 연결되지 않은 경우 403/404 비즈니스 예외를 던진다.
     */
    EmployeeInfo getMe(Principal principal);

    /**
     * 여러 직원 ID의 정보를 한 번에 조회해 (employeeId -> EmployeeInfo) 맵으로 반환한다.
     * 존재하지 않거나 다른 테넌트에 속한 ID는 결과 맵에 포함되지 않는다.
     */
    Map<Long, EmployeeInfo> getByIds(Principal principal, Collection<Long> employeeIds);
}
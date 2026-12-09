package com.goodlifecoder.groupware.approval.client;

import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.util.List;

/**
 * hr-service 서비스 간 직원 조회 API (@HttpExchange).
 * 실제 호출 주소는 http://hr-service/internal/hr/employees/... 이며, 받은 사용자 토큰을 그대로 넘긴다.
 * - /me  : 토큰 sub 에 연결된 직원 (권한 hr:getMyEmployee, 없으면 404)
 * - ?ids : 지정한 직원들 (권한 hr:listEmployeeSummaries, 한 번에 최대 200개, 없는 id·타 회사 id는 결과에서 빠짐)
 */
@HttpExchange("/internal/hr/employees")
public interface HrEmployeeApi {

    @GetExchange("/me")
    HrEmployee me(@RequestHeader(HttpHeaders.AUTHORIZATION) String bearerToken);

    @GetExchange
    HrEmployeePage byIds(
            @RequestHeader(HttpHeaders.AUTHORIZATION) String bearerToken,
            @RequestParam("ids") List<Long> ids
    );

    /** hr 응답 중 결재에 필요한 필드만 받는다. (보관 기간이 지난 퇴사자는 id 외 모두 null) */
    record HrEmployee(Long id, String name, String departmentName, String positionName) {
    }

    record HrEmployeePage(List<HrEmployee> content) {
    }
}

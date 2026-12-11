package com.goodlifecoder.groupware.common.client.hr;

import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.util.List;

/**
 * hr-service 서비스 간 직원 조회 API (@HttpExchange).
 * 주소는 http://hr-service 이며, 받은 사용자 토큰을 그대로 넘긴다.
 * - /me  : 토큰 sub 에 연결된 직원 (권한 hr:getMyEmployee, 없으면 404)
 * - /directory : 직원 찾기 (권한 hr:listEmployeeDirectory, 한 쪽에 최대 200명, 퇴사자 제외).
 *                id 로 조회하는 파라미터가 없어서 호출한 쪽이 필요한 직원만 고른다.
 */
@HttpExchange
public interface HrEmployeeApi {

    @GetExchange("/internal/hr/employees/me")
    HrEmployee me(@RequestHeader(HttpHeaders.AUTHORIZATION) String bearerToken);

    @GetExchange("/hr/employees/directory")
    HrEmployeePage directory(
            @RequestHeader(HttpHeaders.AUTHORIZATION) String bearerToken,
            @RequestParam("page") int page,
            @RequestParam("size") int size
    );

    /** hr 응답 중 결재에 필요한 필드만 받는다. (보관 기간이 지난 퇴사자는 /me 에서 id 외 모두 null) */
    record HrEmployee(Long id, String name, String departmentName, String positionName) {
    }

    record HrEmployeePage(List<HrEmployee> content, int totalPages) {
    }
}

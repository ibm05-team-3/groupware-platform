package com.goodlifecoder.groupware.common.client;

import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/* user-service 호출. 받은 토큰(sub, tenant_id)으로 내 직원 ID를 찾는다 */
@HttpExchange("/user")
public interface UserClient {

    @GetExchange("/me/employee")
    EmployeeRef me();

    record EmployeeRef(Long employeeId) {}
}

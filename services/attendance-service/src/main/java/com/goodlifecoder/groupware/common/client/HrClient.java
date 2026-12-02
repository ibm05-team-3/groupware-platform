package com.goodlifecoder.groupware.common.client;

import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.time.LocalDate;

/* user-service 호출. 받은 토큰(sub, tenant_id)으로 내 직원 ID를 찾는다 */
@HttpExchange("/internal/hr/employees")
public interface HrClient {

    @GetExchange("/me")
    Employee me();

    record Employee(Long id, String name, String departmentName, LocalDate hireDate, String status) {}
}

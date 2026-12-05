package com.goodlifecoder.groupware.common.client;

import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.time.LocalDate;
import java.util.List;

/* hr-service 호출. 받은 토큰(sub, tenant_id)으로 내 직원 ID를 찾는다 */
@HttpExchange("/internal/hr/employees")
public interface HrClient {

    @GetExchange("/me")
    Employee me();

    default Long myEmpId() {
        try {
            return me().id();
        } catch (HttpClientErrorException.NotFound e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "직원 정보가 없습니다");
        }
    }

    @GetExchange("/summaries")
    List<Employee> employees();
    default List<Employee> employeesIn(LocalDate start, LocalDate end) {
        return employees().stream()
                .filter(e -> !e.hireDate().isAfter(end)
                        && (e.resignDate() == null || !e.resignDate().isBefore(start)))
                .toList();
    }

    record Employee(Long id, String name, String departmentName, LocalDate hireDate,
                    LocalDate resignDate, String status) {
        public boolean employedOn(LocalDate d) {   // 입사 전·퇴사 후면 false
            return !d.isBefore(hireDate) && (resignDate == null || !d.isAfter(resignDate));
        }
    }}

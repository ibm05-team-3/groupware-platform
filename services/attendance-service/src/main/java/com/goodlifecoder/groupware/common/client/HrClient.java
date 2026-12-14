package com.goodlifecoder.groupware.common.client;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    /* 그날 재직자 (hr가 입사·퇴사일로 거름). page 0부터, size 최대 200 */
    @GetExchange
    EmpPage employeesOn(@RequestParam String date, @RequestParam int size, @RequestParam int page);

    default List<Employee> employeesIn(LocalDate start, LocalDate end) {
        Map<Long, Employee> all = new LinkedHashMap<>();
        for (LocalDate d : List.of(start, end)) {
            EmpPage p;
            int page = 0;
            do { p = employeesOn(d.toString(), 200, page++);
                p.content().forEach(e -> all.put(e.id(), e)); }
            while (page < p.totalPages());
        }
        return List.copyOf(all.values());
    }

    /* 그낭 재직자 전부 (휴직 포함, onLeave채워짐)*/
    default List<Employee> allOn(LocalDate d){
        List<Employee> all = new ArrayList<>();
        EmpPage p ;
        int page = 0;
        do { p = employeesOn(d.toString(), 200, page++); all.addAll(p.content());}
        while ( (page < p.totalPages()));
        return all;
    }

    /*직원 id 목록으로 한 번에 조회 (퇴사자 포함, 페이지 없음)*/
    @GetExchange
    EmpPage byIds(@RequestParam List<Long> ids);


    record Employee(Long id, String name, String departmentName, LocalDate hireDate,
                    LocalDate resignDate, String status, Boolean onLeave) {
        public boolean employedOn(LocalDate d) {   // 입사 전·퇴사 후면 false
            return !d.isBefore(hireDate) && (resignDate == null || !d.isAfter(resignDate));
        }
    }
    record  EmpPage(List<Employee> content, int totalPages){}
    }

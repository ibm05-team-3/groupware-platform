package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import com.goodlifecoder.groupware.hr.support.TestTenantConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 급여·근태용 직원 조회 (/internal/hr/employees/...) */
class EmployeeLookupApiTest extends ApiTestSupport {

    private static final String URL = "/internal/hr/employees";

    @Autowired
    private EmployeePersonnelService personnelService;
    @Autowired
    private EmployeeService employeeService;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("me: 토큰 sub 에 연결된 직원, 인적사항 없음. 연결 없으면 404")
    void me() throws Exception {
        UUID tenant = newTenant();
        long deptId = createDepartment(tenant, "D1", "개발팀", null);
        long employeeId = createEmployee(tenant, "000101", "김직원", deptId, null, null);
        UUID userId = UUID.randomUUID();
        put(tenant, URL + "/" + employeeId + "/user-id", "{\"userId\": \"" + userId + "\"}").andExpect(status().isOk());

        getAs(URL + "/me", tenant, userId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(employeeId))
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.empNo").value("000101"))
                .andExpect(jsonPath("$.departmentName").value("개발팀"))
                .andExpect(jsonPath("$.mobile").doesNotExist())
                .andExpect(jsonPath("$.onLeave").doesNotExist());
        getAs(URL + "/me", tenant, UUID.randomUUID()).andExpect(status().isNotFound());
        getAs(URL + "/me", newTenant(), userId).andExpect(status().isNotFound()); // 다른 회사
    }

    @Test
    @DisplayName("1명·여러 명: 퇴사자 포함, 다른 회사·없는 id 는 1명이면 404·여러 명이면 뺌, ids 사번순, 200개 넘으면 400")
    void getAndIds() throws Exception {
        UUID tenant = newTenant();
        UUID other = newTenant();
        long deptId = createDepartment(tenant, "D1", "개발팀", null);
        long second = createEmployee(tenant, "000102", "둘째", deptId, null, null);
        long first = createEmployee(tenant, "000101", "첫째", deptId, null, null);
        long otherId = createEmployee(other, "000101", "다른회사", createDepartment(other, "D1", "개발팀", null), null, null);
        inTx(tenant, second, (e, d) -> personnelService.resign(e, d, HistoryContext.none()), "2025-12-31");

        get(tenant, URL + "/" + second)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESIGNED"))
                .andExpect(jsonPath("$.resignDate").value("2025-12-31"))
                .andExpect(jsonPath("$.departmentId").isEmpty());
        get(tenant, URL + "/" + otherId).andExpect(status().isNotFound());

        get(tenant, URL + "?ids=" + second + "," + otherId + "," + first + ",999999&size=1&status=ACTIVE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(contains((int) first, (int) second)))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(1));

        String tooMany = LongStream.rangeClosed(1, 201).mapToObj(Long::toString).collect(Collectors.joining(","));
        get(tenant, URL + "?ids=" + tooMany).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("목록 date: 그날 재직자만 + 그날 휴직 여부, 휴직 기간은 복직 전날까지·from/to 로 거름. date 없으면 퇴사자 빼고 onLeave 없음")
    void listByDateAndLeavePeriods() throws Exception {
        UUID tenant = newTenant();
        long deptId = createDepartment(tenant, "D1", "개발팀", null);
        long active = createEmployee(tenant, "000101", "재직", deptId, null, null);
        long returned = createEmployee(tenant, "000102", "복직함", deptId, null, null);
        long onLeave = createEmployee(tenant, "000103", "휴직중", deptId, null, null);
        long resigned = createEmployee(tenant, "000104", "퇴사", deptId, null, null);
        inTx(tenant, returned, (e, d) -> personnelService.startLeave(e, d, HistoryContext.none()), "2026-03-01");
        inTx(tenant, returned, (e, d) -> personnelService.returnToWork(e, d, HistoryContext.none()), "2026-06-01");
        inTx(tenant, onLeave, (e, d) -> personnelService.startLeave(e, d, HistoryContext.none()), "2026-11-01");
        inTx(tenant, resigned, (e, d) -> personnelService.resign(e, d, HistoryContext.none()), "2025-12-31");

        get(tenant, URL + "?date=2026-04-01")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(contains((int) active, (int) returned, (int) onLeave)))
                .andExpect(jsonPath("$.content[*].onLeave").value(contains(false, true, false)));
        get(tenant, URL + "?date=2025-12-31&status=ACTIVE") // 퇴사일 당일은 재직, status 무시
                .andExpect(jsonPath("$.totalElements").value(4));
        get(tenant, URL + "?date=2024-03-03").andExpect(jsonPath("$.totalElements").value(0)); // 입사 전
        get(tenant, URL)
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].onLeave").doesNotExist());

        get(tenant, URL + "/" + returned + "/leave-periods")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].startDate").value("2026-03-01"))
                .andExpect(jsonPath("$[0].endDate").value("2026-05-31"));
        get(tenant, URL + "/" + returned + "/leave-periods?from=2026-05-31&to=2026-12-31").andExpect(jsonPath("$.length()").value(1));
        get(tenant, URL + "/" + returned + "/leave-periods?from=2026-06-01&to=2026-12-31").andExpect(jsonPath("$.length()").value(0));
        get(tenant, URL + "/" + onLeave + "/leave-periods?from=2026-01-01&to=2026-12-31")
                .andExpect(jsonPath("$[0].startDate").value("2026-11-01"))
                .andExpect(jsonPath("$[0].endDate").isEmpty());
        get(tenant, URL + "/" + active + "/leave-periods?from=2026-12-31&to=2026-01-01").andExpect(status().isBadRequest());
        get(newTenant(), URL + "/" + returned + "/leave-periods").andExpect(status().isNotFound()); // 다른 회사
    }

    /** 발령 확정이 부르는 인사 처리(휴직·복직·퇴사)를 직접 부른다 */
    private void inTx(UUID tenantId, long employeeId, BiConsumer<Employee, LocalDate> action, String date) {
        TenantContext.runAs(tenantId, () -> new TransactionTemplate(transactionManager).executeWithoutResult(s ->
                action.accept(employeeService.lockEmployee(employeeId), LocalDate.parse(date))));
    }

    private org.springframework.test.web.servlet.ResultActions getAs(String url, UUID tenantId, UUID userId) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.get(url)
                .header(TestTenantConfig.TENANT_HEADER, tenantId.toString())
                .header(TestTenantConfig.USER_HEADER, userId.toString()));
    }
}

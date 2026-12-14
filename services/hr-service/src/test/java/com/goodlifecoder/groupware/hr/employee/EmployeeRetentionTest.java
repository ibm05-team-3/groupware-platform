package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EmployeeRetentionTest extends ApiTestSupport {

    private static final LocalDate RESIGN_DATE = LocalDate.of(2025, 1, 31);

    @Autowired
    private EmployeeRetentionService retentionService;
    @Autowired
    private EmployeePersonnelService personnelService;
    @Autowired
    private EmployeeService employeeService;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("보관 기간 지난 퇴사자: id·회사·퇴직 상태만 남기고 비움, 인적 기록 삭제, 인사 이력은 남김. 기간 전·재직자·다른 회사는 그대로, 두 번 돌려도 같음")
    void purgeExpired() throws Exception {
        UUID tenant = newTenant();
        UUID otherTenant = newTenant();
        long deptId = createDepartment(tenant, "D1", "개발팀", null);
        long otherDeptId = createDepartment(otherTenant, "D1", "개발팀", null);
        long expiredId = createEmployee(tenant, "000101", "오래된퇴사자", deptId, null, null);
        long recentId = createEmployee(tenant, "000102", "최근퇴사자", deptId, null, null);
        long activeId = createEmployee(tenant, "000103", "재직자", deptId, null, null);
        long otherTenantId = createEmployee(otherTenant, "000101", "다른회사퇴사자", otherDeptId, null, null);

        post(tenant, "/hr/employees/" + expiredId + "/careers/batch", batch("""
                {"companyName": "이전회사", "startDate": "2013-03-01", "endDate": "2018-02-28"}
                """)).andExpect(status().isNoContent());
        post(tenant, "/hr/employees/" + expiredId + "/licenses/batch", batch("""
                {"licenseName": "정보처리기사", "acquiredDate": "2012-08-15"}
                """)).andExpect(status().isNoContent());
        resign(tenant, expiredId, RESIGN_DATE);
        resign(tenant, recentId, RESIGN_DATE.plusDays(1));
        resign(otherTenant, otherTenantId, RESIGN_DATE);

        // 기준일 = RESIGN_DATE: 그날 이하 퇴사자만 (배치는 오늘 - 5년을 넘긴다)
        assertThat(retentionService.tenantsToPurge(RESIGN_DATE)).contains(tenant, otherTenant);
        assertThat(purge(tenant)).isEqualTo(1);

        get(tenant, "/hr/employees/" + expiredId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(expiredId))
                .andExpect(jsonPath("$.status").value("RESIGNED"))
                .andExpect(jsonPath("$.empNo").isEmpty())
                .andExpect(jsonPath("$.name").isEmpty())
                .andExpect(jsonPath("$.hireDate").isEmpty())
                .andExpect(jsonPath("$.resignDate").isEmpty());
        get(tenant, "/hr/employees/" + expiredId + "/careers").andExpect(jsonPath("$.length()").value(0));
        get(tenant, "/hr/employees/" + expiredId + "/licenses").andExpect(jsonPath("$.length()").value(0));
        get(tenant, "/hr/employees/" + expiredId + "/histories")
                .andExpect(jsonPath("$[?(@.historyType == 'RESIGN')]").isNotEmpty()); // 회사 문서는 남김

        get(tenant, "/hr/employees/" + recentId).andExpect(jsonPath("$.name").value("최근퇴사자"));
        get(tenant, "/hr/employees/" + activeId).andExpect(jsonPath("$.name").value("재직자"));
        get(otherTenant, "/hr/employees/" + otherTenantId).andExpect(jsonPath("$.name").value("다른회사퇴사자"));

        assertThat(purge(tenant)).isZero(); // 퇴사일까지 비워 다시 고르지 않음
        assertThat(retentionService.tenantsToPurge(RESIGN_DATE)).doesNotContain(tenant).contains(otherTenant);
    }

    private void resign(UUID tenantId, long employeeId, LocalDate date) {
        TenantContext.runAs(tenantId, () -> new TransactionTemplate(transactionManager).executeWithoutResult(s ->
                personnelService.resign(employeeService.lockEmployee(employeeId), date, HistoryContext.none())));
    }

    private int purge(UUID tenantId) {
        int[] count = new int[1];
        TenantContext.runAs(tenantId, () -> count[0] = retentionService.purgeExpired(RESIGN_DATE));
        return count[0];
    }
}

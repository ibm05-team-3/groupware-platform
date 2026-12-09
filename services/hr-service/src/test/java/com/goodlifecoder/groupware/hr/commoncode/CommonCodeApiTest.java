package com.goodlifecoder.groupware.hr.commoncode;

import com.goodlifecoder.groupware.hr.employee.dto.EmployeeCreateRequest;
import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CommonCodeApiTest extends ApiTestSupport {

    private static final String GROUP_URL = "/hr/common-code-groups/batch";

    @Test
    @DisplayName("공통코드 그룹·코드 일괄저장, 여러 그룹 한 번에 조회, 미사용 코드는 기본 조회에서 빠짐")
    void saveAndList() throws Exception {
        UUID tenant = newTenant();
        createCodeGroup(tenant, "APPOINTMENT_TYPE", "발령구분");
        createCodeGroup(tenant, "WORK_LOCATION", "근무지역");
        createCodes(tenant, "APPOINTMENT_TYPE", new String[]{"10", "승진", "GENERAL"}, new String[]{"80", "퇴직", "RESIGN"});
        createCodes(tenant, "WORK_LOCATION", new String[]{"01", "본사"});

        get(tenant, "/hr/common-code-groups")
                .andExpect(jsonPath("$.length()").value(2));
        get(tenant, "/hr/common-codes?groupCodes=APPOINTMENT_TYPE,WORK_LOCATION")
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].groupCode").value("APPOINTMENT_TYPE"))
                .andExpect(jsonPath("$[1].ref1").value("RESIGN"));

        long resignId = idOf(get(tenant, "/hr/common-codes?groupCodes=APPOINTMENT_TYPE"), "code", "80");
        post(tenant, "/hr/common-code-groups/APPOINTMENT_TYPE/codes/batch", batch("""
                {"id": %d, "code": "80", "name": "퇴직", "nameEn": "Retirement", "abbrName": "퇴", "sortOrder": 80,
                 "ref1": "RESIGN", "useYn": false}
                """.formatted(resignId))).andExpect(status().isNoContent());

        get(tenant, "/hr/common-codes?groupCodes=APPOINTMENT_TYPE").andExpect(jsonPath("$.length()").value(1));
        get(tenant, "/hr/common-codes?groupCodes=APPOINTMENT_TYPE&useYn=ALL")
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].nameEn").value("Retirement"));
    }

    @Test
    @DisplayName("코드 값·그룹코드는 저장 후 바꿀 수 없다, 중복·형식 오류 → 400, 없는 그룹 → 404")
    void rules() throws Exception {
        UUID tenant = newTenant();
        createCodeGroup(tenant, "WORK_LOCATION", "근무지역");
        createCodes(tenant, "WORK_LOCATION", new String[]{"01", "본사"});
        long codeId = idOf(get(tenant, "/hr/common-codes?groupCodes=WORK_LOCATION"), "code", "01");
        long groupId = idOf(get(tenant, "/hr/common-code-groups"), "groupCode", "WORK_LOCATION");

        post(tenant, "/hr/common-code-groups/WORK_LOCATION/codes/batch", batch("""
                {"id": %d, "code": "09", "name": "본사", "useYn": true}
                """.formatted(codeId))).andExpect(status().isBadRequest());
        post(tenant, GROUP_URL, batch("""
                {"id": %d, "groupCode": "OTHER", "name": "근무지역", "useYn": true}
                """.formatted(groupId))).andExpect(status().isBadRequest());
        post(tenant, "/hr/common-code-groups/WORK_LOCATION/codes/batch", batch("""
                {"code": "01", "name": "중복", "useYn": true}
                """)).andExpect(status().isBadRequest());
        post(tenant, GROUP_URL, batch("""
                {"groupCode": "lower-case", "name": "형식오류", "useYn": true}
                """)).andExpect(status().isBadRequest());
        post(tenant, "/hr/common-code-groups/NO_GROUP/codes/batch", batch("""
                {"code": "01", "name": "없음", "useYn": true}
                """)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("재직 직원이 쓰는 코드·작성중 발령이 쓰는 발령구분은 삭제·사용 중지할 수 없다 (그룹 삭제 포함)")
    void codeInUseCannotBeRemoved() throws Exception {
        UUID tenant = newTenant();
        createCodeGroup(tenant, "EMPLOYMENT_TYPE", "직원구분");
        createCodes(tenant, "EMPLOYMENT_TYPE", new String[]{"10", "정규직"}, new String[]{"20", "계약직"});
        long deptId = createDepartment(tenant, "D100", "개발팀", null);
        createEmployee(tenant, new EmployeeCreateRequest("000101", "홍길동", LocalDate.of(2024, 3, 4),
                deptId, null, null, null, "10", null, null, null));
        String codesUrl = "/hr/common-code-groups/EMPLOYMENT_TYPE/codes/batch";
        long regular = idOf(get(tenant, "/hr/common-codes?groupCodes=EMPLOYMENT_TYPE"), "code", "10");
        long contract = idOf(get(tenant, "/hr/common-codes?groupCodes=EMPLOYMENT_TYPE"), "code", "20");
        long groupId = idOf(get(tenant, "/hr/common-code-groups"), "groupCode", "EMPLOYMENT_TYPE");

        post(tenant, codesUrl, batch("""
                {"id": %d, "code": "10", "name": "정규직", "useYn": false}
                """.formatted(regular))).andExpect(status().isBadRequest());
        post(tenant, codesUrl, batch("", regular)).andExpect(status().isBadRequest());
        post(tenant, GROUP_URL, batch("", groupId)).andExpect(status().isBadRequest());
        // 아무도 안 쓰는 코드는 사용 중지 가능
        post(tenant, codesUrl, batch("""
                {"id": %d, "code": "20", "name": "계약직", "useYn": false}
                """.formatted(contract))).andExpect(status().isNoContent());

        createCodeGroup(tenant, "APPOINTMENT_TYPE", "발령구분");
        createCodes(tenant, "APPOINTMENT_TYPE", new String[]{"30", "전보", "GENERAL"});
        createAppointment(tenant, "2026-07-01", "30", "전보");
        long transfer = idOf(get(tenant, "/hr/common-codes?groupCodes=APPOINTMENT_TYPE"), "code", "30");
        post(tenant, "/hr/common-code-groups/APPOINTMENT_TYPE/codes/batch", batch("", transfer))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("테넌트 격리: B 회사는 A 회사 공통코드를 보거나 고칠 수 없다")
    void tenantIsolation() throws Exception {
        UUID tenantA = newTenant();
        UUID tenantB = newTenant();
        createCodeGroup(tenantA, "WORK_LOCATION", "근무지역");
        createCodes(tenantA, "WORK_LOCATION", new String[]{"01", "본사"});
        long codeOfA = idOf(get(tenantA, "/hr/common-codes?groupCodes=WORK_LOCATION"), "code", "01");

        // B 는 새 회사라 기본 그룹만 생기고 A 의 코드는 보이지 않는다
        get(tenantB, "/hr/common-codes?groupCodes=WORK_LOCATION").andExpect(jsonPath("$.length()").value(0));
        // B 에도 같은 그룹이 있지만 A 의 코드 ID 로는 수정 불가
        post(tenantB, "/hr/common-code-groups/WORK_LOCATION/codes/batch", batch("""
                {"id": %d, "code": "01", "name": "변조", "useYn": true}
                """.formatted(codeOfA))).andExpect(status().isNotFound());

        get(tenantA, "/hr/common-codes?groupCodes=WORK_LOCATION").andExpect(jsonPath("$[0].name").value("본사"));
    }

    @Test
    @DisplayName("새 회사: 첫 조회 때 그룹 12개와 프로그램 고정 코드(발령구분 채용·퇴직·휴직·복직, 근무상태)가 들어간다")
    void newTenantDefaults() throws Exception {
        UUID tenant = newTenant();
        get(tenant, "/hr/common-codes?groupCodes=APPOINTMENT_TYPE")
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[?(@.code == 'A0')].ref1").value("HIRE"))
                .andExpect(jsonPath("$[?(@.code == '80')].ref1").value("RESIGN"))
                .andExpect(jsonPath("$[?(@.code == '70')].ref1").value("LEAVE"))
                .andExpect(jsonPath("$[?(@.code == '75')].ref1").value("RETURN"));
        get(tenant, "/hr/common-codes?groupCodes=WORK_STATUS").andExpect(jsonPath("$.length()").value(3));
        get(tenant, "/hr/common-code-groups").andExpect(jsonPath("$.length()").value(12));
        get(tenant, "/hr/common-codes?groupCodes=WORK_LOCATION").andExpect(jsonPath("$.length()").value(0));

        // 이미 공통코드를 관리 중인 회사(그룹이 하나라도 있음)는 건드리지 않는다
        UUID existing = newTenant();
        createCodeGroup(existing, "WORK_LOCATION", "근무지역");
        get(existing, "/hr/common-code-groups").andExpect(jsonPath("$.length()").value(1));
    }
}

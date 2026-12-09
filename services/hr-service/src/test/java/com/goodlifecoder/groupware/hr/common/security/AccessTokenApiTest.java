package com.goodlifecoder.groupware.hr.common.security;

import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 실제 요청 흐름: 토큰 검증(AccessTokenFilter) → 토큰의 tenant_id·sub 사용 → 권한 검사(PermissionInterceptor) */
class AccessTokenApiTest extends ApiTestSupport {

    private static final String MY_ID = "/internal/hr/employees/me/id";

    @DynamicPropertySource
    static void testPublicKey(DynamicPropertyRegistry registry) {
        registry.add("auth.access-token-public", () -> TestTokens.PUBLIC_KEY_PEM);
    }

    @Test
    @DisplayName("토큰의 tenant_id·sub 로 내 직원 id 조회, 권한 없으면 403, 위조 토큰 401, 다른 회사 토큰 404")
    void myIdWithToken() throws Exception {
        UUID tenant = newTenant();
        long departmentId = createDepartment(tenant, "D100", "개발팀", null);
        long employeeId = createEmployee(tenant, "000101", "홍길동", departmentId, null, null);
        UUID userId = UUID.randomUUID();
        put(tenant, "/internal/hr/employees/" + employeeId + "/user-id", "{\"userId\": \"" + userId + "\"}")
                .andExpect(status().isOk());

        withToken(MY_ID, TestTokens.token(userId, tenant, "hr:getMyId"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(employeeId));
        withToken(MY_ID, TestTokens.token(userId, tenant, "hr:*")).andExpect(status().isOk());
        withToken(MY_ID, TestTokens.token(userId, tenant, "hr:listEmployees")).andExpect(status().isForbidden());
        withToken(MY_ID, TestTokens.token(userId, newTenant(), "hr:getMyId")).andExpect(status().isNotFound());
        withToken(MY_ID, TestTokens.token(userId, tenant, "hr:getMyId") + "x").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("회사 밖·본사 토큰(tenant_id 없음)은 hr:* 가 있어도 403 (로컬 고정 테넌트로 넘어가지 않음), Bearer 가 아닌 헤더는 401")
    void rejectsNonTenantTokenAndMalformedHeader() throws Exception {
        withToken("/hr/employees", TestTokens.token(UUID.randomUUID(), null, "hr:*")).andExpect(status().isForbidden());
        mockMvc.perform(MockMvcRequestBuilders.get("/hr/employees").header("Authorization", "Bearer"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(MockMvcRequestBuilders.get("/hr/employees").header("Authorization", "Basic abc"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("토큰의 회사로만 조회: 다른 회사 직원 id 로 상세 조회하면 404")
    void tenantFromToken() throws Exception {
        UUID tenant = newTenant();
        long departmentId = createDepartment(tenant, "D100", "개발팀", null);
        long employeeId = createEmployee(tenant, "000101", "홍길동", departmentId, null, null);

        withToken("/hr/employees/" + employeeId, TestTokens.token(UUID.randomUUID(), tenant, "hr:getEmployee"))
                .andExpect(status().isOk());
        withToken("/hr/employees/" + employeeId, TestTokens.token(UUID.randomUUID(), newTenant(), "hr:getEmployee"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("계정 연결·해제·내 이름: 각자의 권한이 있어야 하고, 없으면 403")
    void userIdAndMyNamePermissions() throws Exception {
        UUID tenant = newTenant();
        long departmentId = createDepartment(tenant, "D100", "개발팀", null);
        long employeeId = createEmployee(tenant, "000101", "홍길동", departmentId, null, null);
        UUID userId = UUID.randomUUID();
        String url = "/internal/hr/employees/" + employeeId + "/user-id";
        String body = "{\"userId\": \"" + userId + "\"}";

        withToken(MockMvcRequestBuilders.put(url).contentType("application/json").content(body), TestTokens.token(userId, tenant, "hr:getMyName"))
                .andExpect(status().isForbidden());
        withToken(MockMvcRequestBuilders.put(url).contentType("application/json").content(body), TestTokens.token(userId, tenant, "hr:updateEmployeeUserId"))
                .andExpect(status().isOk());

        withToken("/hr/employees/me/name", TestTokens.token(userId, tenant, "hr:getMyId")).andExpect(status().isForbidden());
        withToken("/hr/employees/me/name", TestTokens.token(userId, tenant, "hr:getMyName"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("홍길동"));

        withToken(MockMvcRequestBuilders.delete(url), TestTokens.token(userId, tenant, "hr:updateEmployeeUserId")).andExpect(status().isForbidden());
        withToken(MockMvcRequestBuilders.delete(url), TestTokens.token(userId, tenant, "hr:deleteEmployeeUserId")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("내 인사정보: 토큰 sub 에 연결된 직원만, 비고는 빠짐. 권한 없으면 403, 연결 없거나 사진 없으면 404")
    void myDetail() throws Exception {
        UUID tenant = newTenant();
        long departmentId = createDepartment(tenant, "D100", "개발팀", null);
        long employeeId = createEmployee(tenant, "000101", "홍길동", departmentId, null, null);
        createEmployee(tenant, "000102", "김철수", departmentId, null, null); // 다른 직원은 안 보임
        UUID userId = UUID.randomUUID();
        put(tenant, "/internal/hr/employees/" + employeeId + "/user-id", "{\"userId\": \"" + userId + "\"}")
                .andExpect(status().isOk());
        put(tenant, "/hr/employees/" + employeeId + "/personal", "{\"mobile\": \"010-0000-0000\", \"remark\": \"인사 메모\"}")
                .andExpect(status().isOk());

        withToken("/hr/employees/me", TestTokens.token(userId, tenant, "hr:getMyEmployeeDetail"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(employeeId))
                .andExpect(jsonPath("$.name").value("홍길동"))
                .andExpect(jsonPath("$.departmentName").value("개발팀"))
                .andExpect(jsonPath("$.mobile").value("010-0000-0000"))
                .andExpect(jsonPath("$.remark").doesNotExist());
        withToken("/hr/employees/me", TestTokens.token(userId, tenant, "hr:getMyName")).andExpect(status().isForbidden());
        withToken("/hr/employees/me", TestTokens.token(UUID.randomUUID(), tenant, "hr:getMyEmployeeDetail")).andExpect(status().isNotFound());
        withToken("/hr/employees/me/profile-image", TestTokens.token(userId, tenant, "hr:getMyProfileImage")).andExpect(status().isNotFound());
        withToken("/hr/employees/me/profile-image", TestTokens.token(userId, tenant, "hr:getMyEmployeeDetail")).andExpect(status().isForbidden());
    }

    private ResultActions withToken(String url, String token) throws Exception {
        return withToken(MockMvcRequestBuilders.get(url), token);
    }

    private ResultActions withToken(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + token));
    }
}

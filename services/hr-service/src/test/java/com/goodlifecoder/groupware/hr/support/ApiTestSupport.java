package com.goodlifecoder.groupware.hr.support;

import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.employee.EmployeeService;
import com.goodlifecoder.groupware.hr.employee.HistoryContext;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeCreateRequest;
import com.jayway.jsonpath.JsonPath;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * API 테스트 공통.
 * 테스트마다 UUID.randomUUID() 로 새 테넌트를 만들어 쓰므로 테스트끼리 데이터가 섞이지 않는다
 * (DB 를 비우거나 롤백할 필요가 없고, 그 자체로 테넌트 격리가 계속 검증된다).
 */
// 로컬 실행은 파일 DB(build/h2)라 데이터가 남지만, 테스트는 어디서 돌리든(gradle·IDE) 매번 빈 메모리 DB 로
// (실행 중인 서버가 파일을 잠가 실패하거나, 테스트 데이터가 로컬 DB 에 섞이지 않게)
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:p6spy:h2:mem:hrdb;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;LOCK_TIMEOUT=10000;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create",
        // 테스트 사진은 따로 (로컬 서버 사진 폴더 build/storage 에 쌓이지 않게)
        "hr.storage.dir=build/test-storage",
        // 로그인 회원은 테스트마다 헤더로 정한다 (로컬 고정 회원이 끼면 "회원 없음 → 401" 을 검증할 수 없음)
        "hr.user.fixed-id="
})
@AutoConfigureMockMvc
@Import(TestTenantConfig.class)
public abstract class ApiTestSupport {

    @Autowired
    protected MockMvc mockMvc;
    @Autowired
    private EmployeeService employeeService;

    protected static UUID newTenant() {
        return UUID.randomUUID();
    }

    // ---------- 요청 ----------

    protected ResultActions get(UUID tenantId, String url) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.get(url)
                .header(TestTenantConfig.TENANT_HEADER, tenantId.toString()));
    }

    protected ResultActions post(UUID tenantId, String url, String json) throws Exception {
        return send(HttpMethod.POST, tenantId, url, json);
    }

    protected ResultActions put(UUID tenantId, String url, String json) throws Exception {
        return send(HttpMethod.PUT, tenantId, url, json);
    }

    protected ResultActions delete(UUID tenantId, String url) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.delete(url)
                .header(TestTenantConfig.TENANT_HEADER, tenantId.toString()));
    }

    private ResultActions send(HttpMethod method, UUID tenantId, String url, String json) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.request(method, url)
                .header(TestTenantConfig.TENANT_HEADER, tenantId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .characterEncoding(StandardCharsets.UTF_8)
                .content(json));
    }

    /** 그리드 일괄저장 요청 본문: {"rows": [...], "deletedIds": [...]} */
    protected static String batch(String rowsJson, Long... deletedIds) {
        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < deletedIds.length; i++) {
            ids.append(i == 0 ? "" : ",").append(deletedIds[i]);
        }
        return "{\"rows\": [" + rowsJson + "], \"deletedIds\": [" + ids + "]}";
    }

    // ---------- 응답 읽기 ----------

    protected static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    protected static long readLong(ResultActions result, String path) throws Exception {
        Number value = JsonPath.read(body(result), path);
        return value.longValue();
    }

    /** 조회 응답(목록)에서 코드로 ID 찾기 (일괄저장은 응답 본문이 없으므로 저장 후 조회해서 쓴다) */
    protected static long idOf(ResultActions result, String field, String value) throws Exception {
        List<Number> ids = JsonPath.read(body(result), "$[?(@." + field + "=='" + value + "')].id");
        if (ids.isEmpty()) {
            throw new AssertionError(field + "=" + value + " 인 행이 응답에 없습니다: " + body(result));
        }
        return ids.getFirst().longValue();
    }

    // ---------- 기준정보 만들기 (다른 기능 테스트에서 재사용) ----------

    protected long createDepartment(UUID tenantId, String code, String name, Long parentId) throws Exception {
        String row = """
                {"parentDepartmentId": %s, "code": "%s", "name": "%s", "useYn": true}
                """.formatted(parentId, code, name);
        post(tenantId, "/hr/departments/batch", batch(row)).andExpect(status().isNoContent());
        return idOf(get(tenantId, "/hr/departments?useYn=ALL"), "code", code);
    }

    protected long createPosition(UUID tenantId, String code, String name) throws Exception {
        String row = """
                {"code": "%s", "name": "%s", "sortOrder": 1, "useYn": true}
                """.formatted(code, name);
        post(tenantId, "/hr/positions/batch", batch(row)).andExpect(status().isNoContent());
        return idOf(get(tenantId, "/hr/positions?useYn=ALL"), "code", code);
    }

    protected long createGrade(UUID tenantId, String code, String name) throws Exception {
        String row = """
                {"code": "%s", "name": "%s", "promotionYn": true, "useYn": true}
                """.formatted(code, name);
        post(tenantId, "/hr/grades/batch", batch(row)).andExpect(status().isNoContent());
        return idOf(get(tenantId, "/hr/grades?useYn=ALL"), "code", code);
    }

    protected long createJob(UUID tenantId, String code, String name) throws Exception {
        String row = """
                {"code": "%s", "name": "%s", "useYn": true}
                """.formatted(code, name);
        post(tenantId, "/hr/jobs/batch", batch(row)).andExpect(status().isNoContent());
        return idOf(get(tenantId, "/hr/jobs?useYn=ALL"), "code", code);
    }

    protected void createCodeGroup(UUID tenantId, String groupCode, String name) throws Exception {
        post(tenantId, "/hr/common-code-groups/batch", batch("""
                {"groupCode": "%s", "name": "%s", "useYn": true}
                """.formatted(groupCode, name))).andExpect(status().isNoContent());
    }

    /** codes: {코드, 이름, 참조1(없으면 null)} */
    protected void createCodes(UUID tenantId, String groupCode, String[]... codes) throws Exception {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < codes.length; i++) {
            String ref1 = codes[i].length > 2 ? "\"" + codes[i][2] + "\"" : "null";
            rows.append(i == 0 ? "" : ",").append("""
                    {"code": "%s", "name": "%s", "ref1": %s, "useYn": true}
                    """.formatted(codes[i][0], codes[i][1], ref1));
        }
        post(tenantId, "/hr/common-code-groups/" + groupCode + "/codes/batch", batch(rows.toString()))
                .andExpect(status().isNoContent());
    }

    /** 발령구분 공통코드 (참조1 = 처리 방식) */
    protected void createAppointmentTypes(UUID tenantId) throws Exception {
        createCodeGroup(tenantId, "APPOINTMENT_TYPE", "발령구분");
        createCodes(tenantId, "APPOINTMENT_TYPE",
                new String[]{"10", "승진", "GENERAL"}, new String[]{"30", "전보", "GENERAL"},
                new String[]{"70", "휴직", "LEAVE"}, new String[]{"75", "복직", "RETURN"},
                new String[]{"80", "퇴직", "RESIGN"}, new String[]{"A0", "채용", "HIRE"});
    }

    protected long createEmployee(UUID tenantId, String empNo, String name, long departmentId,
                                  Long positionId, Long gradeId) {
        return createEmployee(tenantId, new EmployeeCreateRequest(empNo, name, LocalDate.of(2024, 3, 4), departmentId,
                positionId, gradeId, null, null, null, null, null));
    }

    /** 테스트용 직원 등록. 등록 API 가 없으므로(채용 발령 확정으로만 등록) 확정이 쓰는 서비스를 바로 부른다 */
    protected long createEmployee(UUID tenantId, EmployeeCreateRequest request) {
        long[] id = new long[1];
        TenantContext.runAs(tenantId, () -> id[0] = employeeService.hire(request, HistoryContext.none()).getId());
        return id[0];
    }

    protected long createAppointment(UUID tenantId, String date, String typeCode, String title) throws Exception {
        return readLong(post(tenantId, "/hr/appointments/batch", batch("""
                {"appointmentDate": "%s", "appointmentTypeCode": "%s", "title": "%s"}
                """.formatted(date, typeCode, title))).andExpect(status().isOk()), "$[0].id");
    }
}

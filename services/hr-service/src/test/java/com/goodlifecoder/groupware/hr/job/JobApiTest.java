package com.goodlifecoder.groupware.hr.job;

import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class JobApiTest extends ApiTestSupport {

    private static final String SAVE_URL = "/hr/jobs/batch";
    private static final String URL = "/hr/jobs";

    @Test
    @DisplayName("그리드 일괄저장: 추가 → 수정 → 행삭제(물리삭제), 코드/명 검색")
    void batchFlow() throws Exception {
        UUID tenant = newTenant();
        post(tenant, SAVE_URL, batch("""
                {"code": "10", "name": "개발", "useYn": true},
                {"code": "20", "name": "영업", "useYn": true}
                """)).andExpect(status().isNoContent());
        long devId = idOf(get(tenant, URL), "code", "10");
        long salesId = idOf(get(tenant, URL), "code", "20");

        post(tenant, SAVE_URL, batch("""
                {"id": %d, "code": "10", "name": "소프트웨어 개발", "useYn": true}
                """.formatted(devId), salesId)).andExpect(status().isNoContent());

        get(tenant, URL).andExpect(jsonPath("$.length()").value(1));
        get(tenant, URL + "?useYn=ALL&keyword=소프트").andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("소프트웨어 개발"));
    }

    @Test
    @DisplayName("테넌트 격리 + 404 + 400")
    void isolationAndErrors() throws Exception {
        UUID tenantA = newTenant();
        UUID tenantB = newTenant();
        long jobOfA = createJob(tenantA, "10", "개발");

        get(tenantB, URL + "/" + jobOfA).andExpect(status().isNotFound());
        post(tenantB, SAVE_URL, batch("""
                {"id": %d, "code": "10", "name": "변조", "useYn": true}
                """.formatted(jobOfA))).andExpect(status().isNotFound());
        get(tenantA, URL + "/" + jobOfA).andExpect(jsonPath("$.name").value("개발"));

        post(tenantA, SAVE_URL, batch("""
                {"code": "10", "name": "중복", "useYn": true}
                """)).andExpect(status().isBadRequest());
    }
}

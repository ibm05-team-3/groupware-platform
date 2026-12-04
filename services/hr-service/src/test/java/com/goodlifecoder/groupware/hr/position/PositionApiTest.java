package com.goodlifecoder.groupware.hr.position;

import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PositionApiTest extends ApiTestSupport {

    private static final String SAVE_URL = "/hr/positions/batch";
    private static final String URL = "/hr/positions";

    @Test
    @DisplayName("그리드 일괄저장: 추가 → 수정 → 행삭제(물리삭제)")
    void batchFlow() throws Exception {
        UUID tenant = newTenant();
        post(tenant, SAVE_URL, batch("""
                {"code": "10", "name": "대표이사", "nameEn": "President", "sortOrder": 10, "useYn": true},
                {"code": "40", "name": "팀장", "sortOrder": 40, "useYn": true}
                """)).andExpect(status().isNoContent());
        get(tenant, URL).andExpect(jsonPath("$.length()").value(2));

        long leaderId = idOf(get(tenant, URL), "code", "40");
        long ceoId = idOf(get(tenant, URL), "code", "10");
        post(tenant, SAVE_URL, batch("""
                {"id": %d, "code": "40", "name": "파트장", "sortOrder": 45, "remark": "개편", "useYn": true}
                """.formatted(leaderId), ceoId)).andExpect(status().isNoContent());

        get(tenant, URL).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("파트장"))
                .andExpect(jsonPath("$[0].remark").value("개편"));
        get(tenant, URL + "/" + ceoId).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("테넌트 격리 + 404 + 400")
    void isolationAndErrors() throws Exception {
        UUID tenantA = newTenant();
        UUID tenantB = newTenant();
        long positionOfA = createPosition(tenantA, "40", "팀장");

        get(tenantB, URL + "?useYn=ALL").andExpect(jsonPath("$.length()").value(0));
        get(tenantB, URL + "/" + positionOfA).andExpect(status().isNotFound());
        post(tenantB, SAVE_URL, batch("", positionOfA)).andExpect(status().isNotFound());
        createPosition(tenantB, "40", "팀장"); // 코드 중복은 테넌트별

        post(tenantA, SAVE_URL, batch("""
                {"code": "40", "name": "중복", "useYn": true}
                """)).andExpect(status().isBadRequest());
        post(tenantA, SAVE_URL, batch("""
                {"code": "", "name": "팀장", "useYn": true}
                """)).andExpect(status().isBadRequest());
    }
}

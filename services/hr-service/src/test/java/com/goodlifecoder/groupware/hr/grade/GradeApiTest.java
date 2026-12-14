package com.goodlifecoder.groupware.hr.grade;

import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GradeApiTest extends ApiTestSupport {

    private static final String SAVE_URL = "/hr/grades/batch";
    private static final String URL = "/hr/grades";

    @Test
    @DisplayName("그리드 일괄저장: 추가 → 수정 → 행삭제(물리삭제), 사용여부·코드/명 조회 조건")
    void batchFlow() throws Exception {
        UUID tenant = newTenant();
        post(tenant, SAVE_URL, batch("""
                {"code": "06", "name": "사원", "promotionYn": true, "sortOrder": 6, "useYn": true},
                {"code": "04", "name": "대리", "promotionYn": true, "sortOrder": 4, "useYn": true},
                {"code": "51", "name": "계약직", "sortOrder": 51, "useYn": true}
                """)).andExpect(status().isNoContent());
        get(tenant, URL).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].name").value("대리"));     // 정렬순번순

        long staffId = idOf(get(tenant, URL), "code", "06");
        long contractId = idOf(get(tenant, URL), "code", "51");

        // 수정 + 행삭제를 한 번에
        post(tenant, SAVE_URL, batch("""
                {"id": %d, "code": "06", "name": "사원", "nameEn": "Staff",
                 "promotionYn": false, "sortOrder": 6, "remark": "신입", "useYn": true}
                """.formatted(staffId), contractId))
                .andExpect(status().isNoContent());

        get(tenant, URL + "?useYn=ALL").andExpect(jsonPath("$.length()").value(2));      // 계약직은 물리삭제
        get(tenant, URL + "/" + contractId).andExpect(status().isNotFound());
        get(tenant, URL + "?useYn=ALL&keyword=사원").andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].nameEn").value("Staff"))
                .andExpect(jsonPath("$[0].promotionYn").value(false))
                .andExpect(jsonPath("$[0].remark").value("신입"));

        // 사용 체크를 끄면 사용 중지 (행은 남음)
        long seniorId = idOf(get(tenant, URL), "code", "04");
        post(tenant, SAVE_URL, batch("""
                {"id": %d, "code": "04", "name": "대리", "sortOrder": 4, "useYn": false}
                """.formatted(seniorId))).andExpect(status().isNoContent());
        get(tenant, URL + "?useYn=N").andExpect(jsonPath("$[0].name").value("대리"));

        // 지운 코드는 같은 요청에서 바로 다시 쓸 수 있다 (DELETE 를 INSERT 보다 먼저 보냄)
        post(tenant, SAVE_URL, batch("""
                {"code": "06", "name": "신입사원", "useYn": true}
                """, staffId)).andExpect(status().isNoContent());
        get(tenant, URL + "?useYn=ALL&keyword=06").andExpect(jsonPath("$[0].name").value("신입사원"));
    }

    @Test
    @DisplayName("테넌트 격리: B 회사는 A 회사 직급을 조회·수정·삭제할 수 없다")
    void tenantIsolation() throws Exception {
        UUID tenantA = newTenant();
        UUID tenantB = newTenant();
        long gradeOfA = createGrade(tenantA, "06", "사원");

        get(tenantB, URL + "?useYn=ALL").andExpect(jsonPath("$.length()").value(0));
        get(tenantB, URL + "/" + gradeOfA).andExpect(status().isNotFound());
        post(tenantB, SAVE_URL, batch("""
                {"id": %d, "code": "06", "name": "변조", "useYn": true}
                """.formatted(gradeOfA))).andExpect(status().isNotFound());
        post(tenantB, SAVE_URL, batch("", gradeOfA)).andExpect(status().isNotFound());

        get(tenantA, URL + "/" + gradeOfA).andExpect(jsonPath("$.name").value("사원"));
    }

    @Test
    @DisplayName("없는 직급 → 404, 입력 오류·코드 중복 → 400, 한 행이라도 실패하면 전체 저장 안 됨")
    void errors() throws Exception {
        UUID tenant = newTenant();
        get(tenant, URL + "/999999").andExpect(status().isNotFound());
        post(tenant, SAVE_URL, batch("""
                {"code": "06", "name": "", "useYn": true}
                """)).andExpect(status().isBadRequest());
        post(tenant, SAVE_URL, batch("""
                {"code": "06", "name": "사원"}
                """)).andExpect(status().isBadRequest()); // 사용여부 누락

        createGrade(tenant, "06", "사원");
        post(tenant, SAVE_URL, batch("""
                {"code": "05", "name": "주임", "useYn": true},
                {"code": "06", "name": "중복", "useYn": true}
                """)).andExpect(status().isBadRequest());
        get(tenant, URL).andExpect(jsonPath("$.length()").value(1)); // 앞 행(주임)도 저장되지 않음
    }
}

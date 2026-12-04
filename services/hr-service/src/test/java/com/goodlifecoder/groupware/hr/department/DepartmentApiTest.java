package com.goodlifecoder.groupware.hr.department;

import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DepartmentApiTest extends ApiTestSupport {

    private static final String SAVE_URL = "/hr/departments/batch";
    private static final String URL = "/hr/departments";

    @Test
    @DisplayName("부서코드 일괄저장: 근무지역·연구행정·위임전결 포함, 조회 조건(근무지역·연구행정·코드/명·사용여부)")
    void batchFlow() throws Exception {
        UUID tenant = newTenant();
        createCodeGroup(tenant, "WORK_LOCATION", "근무지역");
        createCodes(tenant, "WORK_LOCATION", new String[]{"01", "본사"}, new String[]{"02", "지사"});
        createCodeGroup(tenant, "RESEARCH_ADMIN", "연구행정구분");
        createCodes(tenant, "RESEARCH_ADMIN", new String[]{"01", "지원"}, new String[]{"02", "개발"});

        long rootId = createDepartment(tenant, "A0000", "샘플회사", null);
        post(tenant, SAVE_URL, batch("""
                {"parentDepartmentId": %d, "code": "B1000", "name": "경영지원실", "nameEn": "Management",
                 "abbrName": "경지", "workLocationCode": "01", "researchAdminCode": "01", "useYn": true},
                {"parentDepartmentId": %d, "code": "C1000", "name": "개발본부",
                 "workLocationCode": "02", "researchAdminCode": "02", "useYn": true}
                """.formatted(rootId, rootId))).andExpect(status().isNoContent());
        get(tenant, URL).andExpect(jsonPath("$.length()").value(3));

        long mgmtId = idOf(get(tenant, URL), "code", "B1000");
        long devId = idOf(get(tenant, URL), "code", "C1000");

        // 위임전결 부서 지정 + 비고
        post(tenant, SAVE_URL, batch("""
                {"id": %d, "parentDepartmentId": %d, "code": "C1000", "name": "개발본부", "workLocationCode": "02",
                 "researchAdminCode": "02", "delegatedDepartmentId": %d, "remark": "조직개편 시 변경하지말기", "useYn": true}
                """.formatted(devId, rootId, mgmtId))).andExpect(status().isNoContent());

        get(tenant, URL + "/" + devId)
                .andExpect(jsonPath("$.delegatedDepartmentId").value(mgmtId))
                .andExpect(jsonPath("$.parentDepartmentId").value(rootId))
                .andExpect(jsonPath("$.remark").value("조직개편 시 변경하지말기"));
        get(tenant, URL + "?workLocationCode=02").andExpect(jsonPath("$.length()").value(1));
        get(tenant, URL + "?researchAdminCode=01").andExpect(jsonPath("$[0].code").value("B1000"));
        get(tenant, URL + "?keyword=경영").andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].abbrName").value("경지"));

        // 행삭제 = 물리삭제 (경영지원실은 개발본부의 위임전결이라 못 지우고, 아무도 참조하지 않는 개발본부는 지울 수 있다)
        post(tenant, SAVE_URL, batch("", mgmtId)).andExpect(status().isBadRequest());
        post(tenant, SAVE_URL, batch("", devId)).andExpect(status().isNoContent());
        get(tenant, URL + "?useYn=ALL").andExpect(jsonPath("$.length()").value(2));
        get(tenant, URL + "/" + devId).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("부서 목록은 등록 순서: 나중에 추가한 부서는 코드가 앞서도 맨 아래")
    void listInRegistrationOrder() throws Exception {
        UUID tenant = newTenant();
        createDepartment(tenant, "A0000", "샘플회사", null);
        createDepartment(tenant, "12", "12", null);
        get(tenant, URL)
                .andExpect(jsonPath("$[0].code").value("A0000"))
                .andExpect(jsonPath("$[1].code").value("12"));
    }

    @Test
    @DisplayName("공통코드 사용여부 해제: 기본 조회에서 빠지고 새로 저장 불가, 이미 저장된 부서 값은 유지, 다시 체크하면 사용 가능")
    void unusedCommonCode() throws Exception {
        UUID tenant = newTenant();
        String codeUrl = "/hr/common-code-groups/WORK_LOCATION/codes/batch";
        createCodeGroup(tenant, "WORK_LOCATION", "근무지역");
        createCodes(tenant, "WORK_LOCATION", new String[]{"01", "본사"}, new String[]{"02", "지사"});
        long branchId = idOf(get(tenant, "/hr/common-codes?groupCodes=WORK_LOCATION"), "code", "02");
        post(tenant, SAVE_URL, batch("""
                {"code": "B1000", "name": "지사영업팀", "workLocationCode": "02", "useYn": true}
                """)).andExpect(status().isNoContent());
        long deptId = idOf(get(tenant, URL), "code", "B1000");

        // 02 지사 사용 체크 해제
        post(tenant, codeUrl, batch("""
                {"id": %d, "code": "02", "name": "지사", "useYn": false}
                """.formatted(branchId))).andExpect(status().isNoContent());

        // 드롭다운용 기본 조회에서 빠짐 (전체 조회에는 남아 과거 데이터 이름 표시에 씀)
        get(tenant, "/hr/common-codes?groupCodes=WORK_LOCATION").andExpect(jsonPath("$.length()").value(1));
        get(tenant, "/hr/common-codes?groupCodes=WORK_LOCATION&useYn=ALL").andExpect(jsonPath("$.length()").value(2));
        // 새 부서에 02 저장 → 거부
        post(tenant, SAVE_URL, batch("""
                {"code": "C1000", "name": "새부서", "workLocationCode": "02", "useYn": true}
                """)).andExpect(status().isBadRequest());
        // 이미 02 로 저장된 부서는 값이 그대로 남음
        get(tenant, URL + "/" + deptId).andExpect(jsonPath("$.workLocationCode").value("02"));
        // 그 부서를 02 그대로 다시 저장하면 거부 → 다른 근무지역으로 바꿔야 저장됨
        post(tenant, SAVE_URL, batch("""
                {"id": %d, "code": "B1000", "name": "지사영업팀(수정)", "workLocationCode": "02", "useYn": true}
                """.formatted(deptId))).andExpect(status().isBadRequest());
        post(tenant, SAVE_URL, batch("""
                {"id": %d, "code": "B1000", "name": "지사영업팀(수정)", "workLocationCode": "01", "useYn": true}
                """.formatted(deptId))).andExpect(status().isNoContent());

        // 다시 체크하면 사용 가능
        post(tenant, codeUrl, batch("""
                {"id": %d, "code": "02", "name": "지사", "useYn": true}
                """.formatted(branchId))).andExpect(status().isNoContent());
        post(tenant, SAVE_URL, batch("""
                {"code": "C1000", "name": "새부서", "workLocationCode": "02", "useYn": true}
                """)).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("부서 삭제: 다른 부서의 위임전결·발령이 참조하면 400 (사용 중지로 안내), 참조가 없으면 삭제")
    void deleteBlockedByReferences() throws Exception {
        UUID tenant = newTenant();
        long rootId = createDepartment(tenant, "A0000", "샘플회사", null);
        long delegatedId = createDepartment(tenant, "B1000", "경영지원실", rootId);
        long devId = createDepartment(tenant, "C1000", "개발팀", rootId);
        long planId = createDepartment(tenant, "D1000", "기획팀", rootId);
        long freeId = createDepartment(tenant, "E1000", "참조없는팀", rootId);
        post(tenant, SAVE_URL, batch("""
                {"id": %d, "code": "C1000", "name": "개발팀", "delegatedDepartmentId": %d, "useYn": true}
                """.formatted(devId, delegatedId))).andExpect(status().isNoContent());
        post(tenant, SAVE_URL, batch("", delegatedId)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("위임전결")));

        createAppointmentTypes(tenant);
        long employeeId = createEmployee(tenant, "000101", "홍길동", devId, null, null);
        long appointmentId = createAppointment(tenant, "2025-01-01", "30", "전보");
        post(tenant, "/hr/appointments/" + appointmentId + "/items/batch", batch("""
                {"employeeId": %d, "targetDepartmentId": %d}
                """.formatted(employeeId, planId))).andExpect(status().isOk());
        post(tenant, SAVE_URL, batch("", planId)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("발령")));

        post(tenant, SAVE_URL, batch("", freeId)).andExpect(status().isNoContent());

        // 같은 저장에서 위임전결을 비우고 그 부서를 지우면 된다 (수정이 삭제보다 먼저 반영)
        post(tenant, SAVE_URL, batch("""
                {"id": %d, "code": "C1000", "name": "개발팀", "useYn": true}
                """.formatted(devId), delegatedId)).andExpect(status().isNoContent());
        // 상위·하위를 함께 지우면 된다 (하위부터 지움)
        long parentId = createDepartment(tenant, "F1000", "상위", rootId);
        long childId = createDepartment(tenant, "F1100", "하위", parentId);
        post(tenant, SAVE_URL, batch("", parentId, childId)).andExpect(status().isNoContent());
        get(tenant, URL + "/" + childId).andExpect(status().isNotFound());
        // 서로를 위임전결로 둔 두 부서도 함께 지울 수 있다 (먼저 끊고 지움)
        long aId = createDepartment(tenant, "G1000", "가팀", rootId);
        long bId = createDepartment(tenant, "G2000", "나팀", rootId);
        post(tenant, SAVE_URL, batch("""
                {"id": %d, "code": "G1000", "name": "가팀", "delegatedDepartmentId": %d, "useYn": true},
                {"id": %d, "code": "G2000", "name": "나팀", "delegatedDepartmentId": %d, "useYn": true}
                """.formatted(aId, bId, bId, aId))).andExpect(status().isNoContent());
        post(tenant, SAVE_URL, batch("", aId, bId)).andExpect(status().isNoContent());
        get(tenant, URL + "/" + aId).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("업무 규칙 위반 → 400: 하위 부서 있는 부서 사용 중지, 없는 공통코드, 자기 자신을 위임전결, 코드 중복")
    void businessRules() throws Exception {
        UUID tenant = newTenant();
        long rootId = createDepartment(tenant, "A0000", "샘플회사", null);
        createDepartment(tenant, "B1000", "경영지원실", rootId);

        post(tenant, SAVE_URL, batch("", rootId)).andExpect(status().isBadRequest());
        post(tenant, SAVE_URL, batch("""
                {"code": "C1000", "name": "개발본부", "workLocationCode": "99", "useYn": true}
                """)).andExpect(status().isBadRequest());
        post(tenant, SAVE_URL, batch("""
                {"id": %d, "code": "A0000", "name": "샘플회사", "delegatedDepartmentId": %d, "useYn": true}
                """.formatted(rootId, rootId))).andExpect(status().isBadRequest());
        post(tenant, SAVE_URL, batch("""
                {"code": "A0000", "name": "중복", "useYn": true}
                """)).andExpect(status().isBadRequest());
        post(tenant, SAVE_URL, batch("""
                {"code": "D1000", "name": "", "useYn": true}
                """)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("테넌트 격리: B 회사는 A 회사 부서를 조회·수정·삭제·상위부서·위임전결로 쓸 수 없다")
    void tenantIsolation() throws Exception {
        UUID tenantA = newTenant();
        UUID tenantB = newTenant();
        long deptOfA = createDepartment(tenantA, "A0000", "A회사", null);

        get(tenantB, URL + "?useYn=ALL").andExpect(jsonPath("$.length()").value(0));
        get(tenantB, URL + "/" + deptOfA).andExpect(status().isNotFound());
        post(tenantB, SAVE_URL, batch("""
                {"id": %d, "code": "HACK", "name": "변조", "useYn": true}
                """.formatted(deptOfA))).andExpect(status().isNotFound());
        post(tenantB, SAVE_URL, batch("", deptOfA)).andExpect(status().isNotFound());
        post(tenantB, SAVE_URL, batch("""
                {"parentDepartmentId": %d, "code": "B0000", "name": "침투팀", "useYn": true}
                """.formatted(deptOfA))).andExpect(status().isBadRequest());
        post(tenantB, SAVE_URL, batch("""
                {"code": "B0000", "name": "침투팀", "delegatedDepartmentId": %d, "useYn": true}
                """.formatted(deptOfA))).andExpect(status().isBadRequest());

        createDepartment(tenantB, "A0000", "B회사", null); // 코드 중복은 테넌트별
        get(tenantA, URL + "/" + deptOfA).andExpect(jsonPath("$.name").value("A회사"));
    }
}

package com.goodlifecoder.groupware.hr.orgchart;

import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OrgChartApiTest extends ApiTestSupport {

    private static final String URL = "/hr/org-charts";

    private UUID tenant;
    private long rootId;
    private long mgmtId;
    private long devHqId;
    private long devTeamId;
    private long headId;

    @BeforeEach
    void setUp() throws Exception {
        tenant = newTenant();
        rootId = createDepartment(tenant, "A0000", "샘플회사", null);
        mgmtId = createDepartment(tenant, "B1000", "경영지원실", rootId);
        devHqId = createDepartment(tenant, "C1000", "개발본부", rootId);
        devTeamId = createDepartment(tenant, "C1100", "개발1팀", devHqId);
        long leader = createPosition(tenant, "P35", "실장");
        headId = createEmployee(tenant, "000101", "홍길동", mgmtId, leader, null);
    }

    private long createChart(UUID tenantId, String date) throws Exception {
        return readLong(post(tenantId, URL + "/batch", batch("""
                {"revisionDate": "%s", "name": "%s 조직도"}
                """.formatted(date, date))).andExpect(status().isOk()), "$[0].id");
    }

    /** C1100 을 B1000 밑으로, B1000 부서장 지정 */
    private String movedTree(Long head) {
        return """
                [{"departmentId": %d, "parentDepartmentId": null, "sortOrder": 0},
                 {"departmentId": %d, "parentDepartmentId": %d, "sortOrder": 1, "headEmployeeId": %s},
                 {"departmentId": %d, "parentDepartmentId": %d, "sortOrder": 2},
                 {"departmentId": %d, "parentDepartmentId": %d, "sortOrder": 0}]
                """.formatted(rootId, mgmtId, rootId, head, devHqId, rootId, devTeamId, mgmtId);
    }

    /** 지금 부서 구조 그대로 (부서장 없음) */
    private String currentTree() {
        return """
                [{"departmentId": %d, "parentDepartmentId": null, "sortOrder": 0},
                 {"departmentId": %d, "parentDepartmentId": %d, "sortOrder": 0},
                 {"departmentId": %d, "parentDepartmentId": %d, "sortOrder": 1},
                 {"departmentId": %d, "parentDepartmentId": %d, "sortOrder": 0}]
                """.formatted(rootId, mgmtId, rootId, devHqId, rootId, devTeamId, devHqId);
    }

    @Test
    @DisplayName("조직추가(최상위 부서만) → 트리 저장(이동·부서장) → 확정 시 부서 테이블에 반영")
    void createSaveConfirm() throws Exception {
        long chartId = createChart(tenant, "2026-01-01");
        get(tenant, "/hr/org-charts")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].confirmedYn").value(false));

        // 새 조직도에는 최상위 부서(회사)만
        get(tenant, "/hr/org-charts/" + chartId + "/items")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].departmentCode").value("A0000"))
                .andExpect(jsonPath("$[0].depth").value(0));

        put(tenant, URL + "/" + chartId + "/items", movedTree(headId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].departmentCode").value("B1000"))
                .andExpect(jsonPath("$[1].headName").value("홍길동"))
                .andExpect(jsonPath("$[1].headPositionName").value("실장"))
                .andExpect(jsonPath("$[2].departmentCode").value("C1100"))   // B1000 바로 밑
                .andExpect(jsonPath("$[2].depth").value(2));

        // 확정 전에는 부서 테이블 그대로
        get(tenant, "/hr/departments/" + devTeamId).andExpect(jsonPath("$.parentDepartmentId").value(devHqId));

        post(tenant, URL + "/" + chartId + "/confirmation", "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmedYn").value(true));
        get(tenant, "/hr/departments/" + devTeamId).andExpect(jsonPath("$.parentDepartmentId").value(mgmtId));
        get(tenant, "/hr/departments/" + mgmtId).andExpect(jsonPath("$.headEmployeeId").value(headId));

        // 확정된 조직도는 수정 불가
        put(tenant, URL + "/" + chartId + "/items", movedTree(null)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("확정취소는 가장 최근 확정만, 취소하면 직전 확정 조직도가 다시 반영된다")
    void cancelRestoresPrevious() throws Exception {
        long first = createChart(tenant, "2026-01-01");
        put(tenant, URL + "/" + first + "/items", currentTree()).andExpect(status().isOk());
        post(tenant, URL + "/" + first + "/confirmation", "").andExpect(status().isOk());

        long second = createChart(tenant, "2026-07-01");
        put(tenant, URL + "/" + second + "/items", movedTree(headId)).andExpect(status().isOk());
        post(tenant, URL + "/" + second + "/confirmation", "").andExpect(status().isOk());
        get(tenant, "/hr/departments/" + devTeamId).andExpect(jsonPath("$.parentDepartmentId").value(mgmtId));

        delete(tenant, URL + "/" + first + "/confirmation").andExpect(status().isBadRequest());
        delete(tenant, URL + "/" + second + "/confirmation").andExpect(status().isNoContent());
        get(tenant, "/hr/departments/" + devTeamId).andExpect(jsonPath("$.parentDepartmentId").value(devHqId));
        get(tenant, "/hr/org-charts").andExpect(jsonPath("$[0].confirmedYn").value(false));
    }

    @Test
    @DisplayName("조직추가: 부서코드에서 새로 만든(아직 배치 안 된) 부서는 최상위로 넣지 않는다")
    void newChartSkipsUnplacedDepartments() throws Exception {
        long first = createChart(tenant, "2026-01-01");
        put(tenant, URL + "/" + first + "/items", currentTree()).andExpect(status().isOk());
        post(tenant, URL + "/" + first + "/confirmation", "").andExpect(status().isOk());
        createDepartment(tenant, "12", "12", null); // 상위 부서 없이 등록

        long second = createChart(tenant, "2026-11-25");
        get(tenant, "/hr/org-charts/" + second + "/items")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].departmentCode").value("A0000"));
    }

    @Test
    @DisplayName("조직추가: 최근 확정 조직도의 회사 부서가 사용 중지돼 하나도 안 남으면, 하위를 거느린 최상위 부서로 시작 (빈 조직도 방지, 배치 안 한 새 부서는 제외)")
    void newChartFallsBackWhenConfirmedRootGone() throws Exception {
        UUID small = newTenant();
        long oldRoot = createDepartment(small, "R0000", "옛회사", null);
        long first = createChart(small, "2026-01-01"); // 옛회사만
        post(small, URL + "/" + first + "/confirmation", "").andExpect(status().isOk());
        post(small, "/hr/departments/batch", batch("""
                {"id": %d, "code": "R0000", "name": "옛회사", "useYn": false}
                """.formatted(oldRoot))).andExpect(status().isNoContent());
        long newRoot = createDepartment(small, "S0000", "새회사", null);
        createDepartment(small, "S1000", "새회사 팀", newRoot);
        createDepartment(small, "T0000", "아직 배치 안 한 팀", null); // 하위가 없으니 회사로 보지 않음

        long second = createChart(small, "2026-11-25");
        get(small, "/hr/org-charts/" + second + "/items")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].departmentCode").value("S0000"));
    }

    @Test
    @DisplayName("트리 규칙 위반 → 400: 순환, 같은 부서 두 번, 상위 부서가 조직도에 없음, 다른 회사 부서장")
    void treeRules() throws Exception {
        long chartId = createChart(tenant, "2026-01-01");
        String url = URL + "/" + chartId + "/items";

        put(tenant, url, """
                [{"departmentId": %d, "parentDepartmentId": %d, "sortOrder": 0},
                 {"departmentId": %d, "parentDepartmentId": %d, "sortOrder": 0}]
                """.formatted(devHqId, devTeamId, devTeamId, devHqId)).andExpect(status().isBadRequest());
        put(tenant, url, """
                [{"departmentId": %d, "sortOrder": 0}, {"departmentId": %d, "sortOrder": 1}]
                """.formatted(rootId, rootId)).andExpect(status().isBadRequest());
        put(tenant, url, """
                [{"departmentId": %d, "parentDepartmentId": %d, "sortOrder": 0}]
                """.formatted(devTeamId, devHqId)).andExpect(status().isBadRequest());

        UUID other = newTenant();
        long otherDept = createDepartment(other, "X1", "다른회사", null);
        long otherEmployee = createEmployee(other, "900001", "외부인", otherDept, null, null);
        put(tenant, url, """
                [{"departmentId": %d, "sortOrder": 0, "headEmployeeId": %d}]
                """.formatted(rootId, otherEmployee)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("조직도복사: 확정된 조직도의 트리를 선택한 미확정 조직도로 가져온다. 미확정에서 가져오기·확정된 곳에 넣기는 400")
    void copy() throws Exception {
        long confirmed = createChart(tenant, "2026-01-01");
        put(tenant, URL + "/" + confirmed + "/items", movedTree(headId)).andExpect(status().isOk());
        post(tenant, URL + "/" + confirmed + "/confirmation", "").andExpect(status().isOk());
        long noHeads = createChart(tenant, "2026-03-01");
        put(tenant, URL + "/" + noHeads + "/items", currentTree()).andExpect(status().isOk());
        post(tenant, URL + "/" + noHeads + "/confirmation", "").andExpect(status().isOk());

        long target = createChart(tenant, "2026-07-01");
        post(tenant, URL + "/" + target + "/copy?sourceId=" + confirmed, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[1].headName").value("홍길동"))
                .andExpect(jsonPath("$[2].departmentCode").value("C1100"));
        // 부서장이 하나도 없는 조직도도 복사된다
        post(tenant, URL + "/" + target + "/copy?sourceId=" + noHeads, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[1].headName").doesNotExist());

        long draft = createChart(tenant, "2026-08-01");
        post(tenant, URL + "/" + target + "/copy?sourceId=" + draft, "").andExpect(status().isBadRequest());
        post(tenant, URL + "/" + confirmed + "/copy?sourceId=" + noHeads, "").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("조직도복사: 그사이 사용 중지된 부서는 빠지고, 그 하위는 최상위가 아니라 남아 있는 가장 가까운 상위 부서 밑으로")
    void copyAttachesOrphanToNearestAncestor() throws Exception {
        long old = createChart(tenant, "2026-01-01");
        put(tenant, URL + "/" + old + "/items", currentTree()).andExpect(status().isOk()); // 개발1팀 → 개발본부 밑
        post(tenant, URL + "/" + old + "/confirmation", "").andExpect(status().isOk());
        long moved = createChart(tenant, "2026-03-01");
        put(tenant, URL + "/" + moved + "/items", movedTree(null)).andExpect(status().isOk()); // 개발1팀 → 경영지원실 밑
        post(tenant, URL + "/" + moved + "/confirmation", "").andExpect(status().isOk());
        // 개발본부는 이제 하위가 없어 사용 중지할 수 있다
        post(tenant, "/hr/departments/batch", batch("""
                {"id": %d, "code": "C1000", "name": "개발본부", "useYn": false}
                """.formatted(devHqId))).andExpect(status().isNoContent());

        long target = createChart(tenant, "2026-07-01");
        post(tenant, URL + "/" + target + "/copy?sourceId=" + old, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[?(@.departmentCode=='C1100')].parentDepartmentId").value(contains((int) rootId)))
                .andExpect(jsonPath("$[?(@.departmentCode=='C1100')].depth").value(contains(1)))
                // 회사의 원래 하위(경영지원실 0) 뒤로 — 순서 번호가 겹치지 않게
                .andExpect(jsonPath("$[?(@.departmentCode=='C1100')].sortOrder").value(contains(1)));
    }

    @Test
    @DisplayName("테넌트 격리: B 회사는 A 회사 조직도를 보거나 고칠 수 없고, A 회사 부서를 넣을 수 없다")
    void tenantIsolation() throws Exception {
        long chartOfA = createChart(tenant, "2026-01-01");
        UUID tenantB = newTenant();

        get(tenantB, "/hr/org-charts").andExpect(jsonPath("$.length()").value(0));
        get(tenantB, "/hr/org-charts/" + chartOfA + "/items").andExpect(status().isNotFound());
        put(tenantB, URL + "/" + chartOfA + "/items", "[]").andExpect(status().isNotFound());
        post(tenantB, URL + "/" + chartOfA + "/confirmation", "").andExpect(status().isNotFound());
        post(tenantB, URL + "/" + chartOfA + "/copy?sourceId=" + chartOfA, "").andExpect(status().isNotFound());

        long chartOfB = createChart(tenantB, "2026-01-01");
        put(tenantB, URL + "/" + chartOfB + "/items", """
                [{"departmentId": %d, "sortOrder": 0}]
                """.formatted(rootId)).andExpect(status().isBadRequest());

        get(tenant, "/hr/org-charts/" + chartOfA + "/items").andExpect(jsonPath("$.length()").value(1));
    }
}

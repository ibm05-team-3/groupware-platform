package com.goodlifecoder.groupware.hr.appointment;

import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AppointmentApiTest extends ApiTestSupport {

    private static final String URL = "/hr/appointments";

    private UUID tenant;
    private long devTeamId;
    private long planTeamId;
    private long leaderId;
    private long staffGradeId;
    private long seniorGradeId;

    @BeforeEach
    void setUp() throws Exception {
        tenant = newTenant();
        long hqId = createDepartment(tenant, "D100", "기술본부", null);
        devTeamId = createDepartment(tenant, "D110", "개발팀", hqId);
        planTeamId = createDepartment(tenant, "D120", "기획팀", hqId);
        leaderId = createPosition(tenant, "P40", "팀장");
        staffGradeId = createGrade(tenant, "G10", "사원");
        seniorGradeId = createGrade(tenant, "G20", "대리");
        createAppointmentTypes(tenant);
    }

    private ResultActions saveItem(UUID tenantId, long appointmentId, String rowJson) throws Exception {
        return post(tenantId, URL + "/" + appointmentId + "/items/batch", batch(rowJson));
    }

    private ResultActions confirm(UUID tenantId, long appointmentId) throws Exception {
        return post(tenantId, URL + "/" + appointmentId + "/confirmation", "");
    }

    private ResultActions cancel(UUID tenantId, long appointmentId) throws Exception {
        return delete(tenantId, URL + "/" + appointmentId + "/confirmation");
    }

    @Test
    @DisplayName("작성 → 대상자 입력 → 확정: 소속·직급이 바뀌고 이력에 발령구분이 남는다 → 확정취소: 원래대로")
    void confirmAndCancel() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);
        long appointmentId = createAppointment(tenant, "2025-01-01", "30", "정기 전보");

        get(tenant, "/hr/appointments?from=2025-01-01&to=2025-01-31")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].docNo").value(startsWith(String.valueOf(LocalDate.now().getYear()))))
                .andExpect(jsonPath("$[0].appointmentTypeName").value("전보"))
                .andExpect(jsonPath("$[0].status").value("DRAFT"))
                .andExpect(jsonPath("$[0].itemCount").value(0));

        saveItem(tenant, appointmentId, """
                {"employeeId": %d, "targetDepartmentId": %d, "targetPositionId": %d, "targetGradeId": %d,
                 "remark": "기획팀 팀장 발령"}
                """.formatted(employeeId, planTeamId, leaderId, seniorGradeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].empNo").value("000101"))
                .andExpect(jsonPath("$[0].currentDepartmentName").value("개발팀"))
                .andExpect(jsonPath("$[0].targetDepartmentName").value("기획팀"))
                .andExpect(jsonPath("$[0].targetGradeName").value("대리"))
                .andExpect(jsonPath("$[0].confirmed").value(false));

        // 작성중에는 직원 정보에 영향 없음
        get(tenant, "/hr/employees/" + employeeId).andExpect(jsonPath("$.departmentName").value("개발팀"));

        confirm(tenant, appointmentId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.itemCount").value(1));

        get(tenant, "/hr/employees/" + employeeId)
                .andExpect(jsonPath("$.departmentName").value("기획팀"))
                .andExpect(jsonPath("$.positionName").value("팀장"))
                .andExpect(jsonPath("$.gradeName").value("대리"));
        // 앞 소속은 끝나고 현재 주소속은 새 부서 1건만
        assertEquals(1, currentMainCount(employeeId));
        get(tenant, "/hr/employees/" + employeeId + "/histories")
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].appointmentTypeName").value("전보"))
                .andExpect(jsonPath("$[0].appointmentId").value(appointmentId));
        get(tenant, "/hr/employees/" + employeeId + "/appointments")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].beforeDepartmentName").value("개발팀"))
                .andExpect(jsonPath("$[0].targetDepartmentName").value("기획팀"))
                .andExpect(jsonPath("$[0].remark").value("기획팀 팀장 발령"));
        // 확정된 발령은 확정 순간 스냅샷을 "발령 전" 으로 보여준다
        get(tenant, "/hr/appointments/" + appointmentId + "/items")
                .andExpect(jsonPath("$[0].currentDepartmentName").value("개발팀"))
                .andExpect(jsonPath("$[0].confirmed").value(true));

        // 확정된 발령은 수정 불가
        saveItem(tenant, appointmentId, """
                {"employeeId": %d}
                """.formatted(employeeId)).andExpect(status().isBadRequest());
        post(tenant, URL + "/batch", batch("""
                {"id": %d, "appointmentDate": "2025-02-01", "appointmentTypeCode": "30", "title": "변경"}
                """.formatted(appointmentId))).andExpect(status().isBadRequest());

        cancel(tenant, appointmentId).andExpect(status().isNoContent());
        get(tenant, "/hr/employees/" + employeeId)
                .andExpect(jsonPath("$.departmentName").value("개발팀"))
                .andExpect(jsonPath("$.positionName").value(nullValue()))
                .andExpect(jsonPath("$.gradeName").value("사원"));
        assertEquals(1, currentMainCount(employeeId)); // 발령 소속은 지워지고 원래 소속만 다시 열림
        get(tenant, "/hr/employees/" + employeeId + "/histories").andExpect(jsonPath("$.length()").value(1));
        get(tenant, "/hr/employees/" + employeeId + "/appointments").andExpect(jsonPath("$.length()").value(0));
        get(tenant, "/hr/appointments?from=2025-01-01&to=2025-01-31")
                .andExpect(jsonPath("$[0].status").value("DRAFT"));
    }

    @Test
    @DisplayName("확정처리·확정취소는 발령목록 대상자 전원: 주발령정보로 바뀌고, 취소하면 발령대상자(확정 직전) 값으로 — 부서·직위·직급·직무·직원구분·직종·사업장 모두")
    void confirmAndCancelAllTargets() throws Exception {
        long devJob = createJob(tenant, "J10", "개발");
        long planJob = createJob(tenant, "J20", "기획");
        createCodeGroup(tenant, "EMPLOYMENT_TYPE", "직원구분");
        createCodes(tenant, "EMPLOYMENT_TYPE", new String[]{"10", "정규직"}, new String[]{"20", "계약직"});
        createCodeGroup(tenant, "JOB_FAMILY", "직종");
        createCodes(tenant, "JOB_FAMILY", new String[]{"10", "연구직"}, new String[]{"20", "사무직"});
        createCodeGroup(tenant, "WORKPLACE", "사업장");
        createCodes(tenant, "WORKPLACE", new String[]{"10", "본사"}, new String[]{"20", "지사"});
        long[] employees = {
                createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId),
                createEmployee(tenant, "000102", "김철수", devTeamId, null, staffGradeId),
        };
        String firstRow = """
                {"employeeId": %d, "targetDepartmentId": %d, "targetGradeId": %d, "targetJobId": %d,
                 "targetEmploymentTypeCode": "10", "targetJobFamilyCode": "10", "targetWorkplaceCode": "10"}""";
        String secondRow = """
                {"employeeId": %d, "targetDepartmentId": %d, "targetPositionId": %d, "targetGradeId": %d, "targetJobId": %d,
                 "targetEmploymentTypeCode": "20", "targetJobFamilyCode": "20", "targetWorkplaceCode": "20"}""";

        // 첫 발령(확정) = 두 번째 발령의 발령대상자 값이 될 상태
        long first = createAppointment(tenant, "2025-01-01", "30", "첫 발령");
        saveItem(tenant, first, firstRow.formatted(employees[0], devTeamId, staffGradeId, devJob) + ","
                + firstRow.formatted(employees[1], devTeamId, staffGradeId, devJob)).andExpect(status().isOk());
        confirm(tenant, first).andExpect(status().isOk());

        // 두 번째 발령: 두 사람 모두 전부 바꿔서 확정
        long second = createAppointment(tenant, "2025-02-01", "10", "두 번째 발령");
        saveItem(tenant, second, secondRow.formatted(employees[0], planTeamId, leaderId, seniorGradeId, planJob) + ","
                + secondRow.formatted(employees[1], planTeamId, leaderId, seniorGradeId, planJob)).andExpect(status().isOk());
        confirm(tenant, second).andExpect(status().isOk());
        for (long employeeId : employees) {
            get(tenant, "/hr/employees/" + employeeId)
                    .andExpect(jsonPath("$.departmentName").value("기획팀"))
                    .andExpect(jsonPath("$.positionName").value("팀장"))
                    .andExpect(jsonPath("$.gradeName").value("대리"))
                    .andExpect(jsonPath("$.jobName").value("기획"))
                    .andExpect(jsonPath("$.employmentTypeCode").value("20"))
                    .andExpect(jsonPath("$.jobFamilyCode").value("20"))
                    .andExpect(jsonPath("$.workplaceCode").value("20"));
        }

        // 확정된 발령의 대상자 정보 = 확정 직전 값 (화면 '발령대상자')
        get(tenant, "/hr/appointments/" + second + "/items")
                .andExpect(jsonPath("$[0].currentDepartmentName").value("개발팀"))
                .andExpect(jsonPath("$[0].currentJobName").value("개발"))
                .andExpect(jsonPath("$[1].currentEmploymentTypeCode").value("10"));

        cancel(tenant, second).andExpect(status().isNoContent());
        for (long employeeId : employees) {
            get(tenant, "/hr/employees/" + employeeId)
                    .andExpect(jsonPath("$.departmentName").value("개발팀"))
                    .andExpect(jsonPath("$.positionName").value(nullValue()))
                    .andExpect(jsonPath("$.gradeName").value("사원"))
                    .andExpect(jsonPath("$.jobName").value("개발"))
                    .andExpect(jsonPath("$.employmentTypeCode").value("10"))
                    .andExpect(jsonPath("$.jobFamilyCode").value("10"))
                    .andExpect(jsonPath("$.workplaceCode").value("10"));
            assertEquals(1, currentMainCount(employeeId));
        }
    }

    @Test
    @DisplayName("조회 순서: 작성중이 위, 같은 상태 안에서는 발령일자 최근순")
    void listOrder() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);
        long confirmed = createAppointment(tenant, "2025-03-01", "30", "확정 전보");
        saveItem(tenant, confirmed, """
                {"employeeId": %d, "targetDepartmentId": %d}
                """.formatted(employeeId, planTeamId)).andExpect(status().isOk());
        confirm(tenant, confirmed).andExpect(status().isOk());
        createAppointment(tenant, "2025-01-01", "10", "작성중 1월");
        createAppointment(tenant, "2025-02-01", "10", "작성중 2월");

        get(tenant, "/hr/appointments?from=2025-01-01&to=2025-12-31")
                .andExpect(jsonPath("$[0].title").value("작성중 2월"))
                .andExpect(jsonPath("$[1].title").value("작성중 1월"))
                .andExpect(jsonPath("$[2].title").value("확정 전보"));
    }

    @Test
    @DisplayName("발령할 이유 확인: 전보(참조2 DEPARTMENT)는 같은 부서, 승진(참조2 GRADE)은 같은 직급, 퇴직은 입사일 전이면 400")
    void validateChange() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId); // 입사일 2024-03-04
        setAppointmentTypeRef2("30", "전보", "DEPARTMENT");
        setAppointmentTypeRef2("10", "승진", "GRADE");

        long transfer = createAppointment(tenant, "2025-01-01", "30", "전보");
        saveItem(tenant, transfer, """
                {"employeeId": %d, "targetDepartmentId": %d}
                """.formatted(employeeId, devTeamId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("홍길동: 전보 발령인데 발령부서가 현재 부서와 같습니다."));
        saveItem(tenant, transfer, """
                {"employeeId": %d, "targetDepartmentId": %d}
                """.formatted(employeeId, planTeamId)).andExpect(status().isOk());

        long promotion = createAppointment(tenant, "2025-01-01", "10", "승진");
        saveItem(tenant, promotion, """
                {"employeeId": %d, "targetGradeId": %d}
                """.formatted(employeeId, staffGradeId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("홍길동: 승진 발령인데 발령직급이 현재 직급과 같습니다."));
        saveItem(tenant, promotion, """
                {"employeeId": %d, "targetGradeId": %d}
                """.formatted(employeeId, seniorGradeId)).andExpect(status().isOk());

        long resign = createAppointment(tenant, "2024-03-01", "80", "퇴직");
        saveItem(tenant, resign, """
                {"employeeId": %d}
                """.formatted(employeeId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("입사일자(2024-03-04)보다 빠릅니다")));
    }

    private void setAppointmentTypeRef2(String code, String name, String ref2) throws Exception {
        long codeId = idOf(get(tenant, "/hr/common-codes?groupCodes=APPOINTMENT_TYPE&useYn=ALL"), "code", code);
        post(tenant, "/hr/common-code-groups/APPOINTMENT_TYPE/codes/batch", batch("""
                {"id": %d, "code": "%s", "name": "%s", "ref1": "GENERAL", "ref2": "%s", "useYn": true}
                """.formatted(codeId, code, name, ref2))).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("확정취소는 나중 발령부터: 같은 직원의 나중 발령이 확정돼 있으면 앞 발령은 취소 불가")
    void cancelOrder() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);
        long first = createAppointment(tenant, "2025-01-01", "30", "전보");
        saveItem(tenant, first, """
                {"employeeId": %d, "targetDepartmentId": %d}
                """.formatted(employeeId, planTeamId)).andExpect(status().isOk());
        confirm(tenant, first).andExpect(status().isOk());

        long second = createAppointment(tenant, "2025-03-01", "10", "승진");
        saveItem(tenant, second, """
                {"employeeId": %d, "targetGradeId": %d}
                """.formatted(employeeId, seniorGradeId)).andExpect(status().isOk());
        confirm(tenant, second).andExpect(status().isOk());

        cancel(tenant, first).andExpect(status().isBadRequest());
        cancel(tenant, second).andExpect(status().isNoContent());
        cancel(tenant, first).andExpect(status().isNoContent());
        get(tenant, "/hr/employees/" + employeeId)
                .andExpect(jsonPath("$.departmentName").value("개발팀"))
                .andExpect(jsonPath("$.gradeName").value("사원"));
    }

    @Test
    @DisplayName("휴직·복직")
    void leaveAndReturn() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);

        long leave = createAppointment(tenant, "2025-01-01", "70", "육아휴직");
        saveItem(tenant, leave, """
                {"employeeId": %d, "payRate": 80, "excludeServiceYn": true,
                 "expectedEndDate": "2025-12-31", "targetDepartmentId": %d, "targetGradeId": %d}
                """.formatted(employeeId, planTeamId, seniorGradeId)).andExpect(status().isOk());
        // 휴직은 주발령정보를 쓰지 않아 저장하지 않는다 (종료예정일자는 저장)
        get(tenant, "/hr/appointments/" + leave + "/items")
                .andExpect(jsonPath("$[0].targetDepartmentId").doesNotExist())
                .andExpect(jsonPath("$[0].targetGradeId").doesNotExist())
                .andExpect(jsonPath("$[0].expectedEndDate").value("2025-12-31"));
        confirm(tenant, leave).andExpect(status().isOk());
        get(tenant, "/hr/employees/" + employeeId) // 휴직은 근무상태만 바뀐다 (부서·직급 그대로)
                .andExpect(jsonPath("$.status").value("ON_LEAVE"))
                .andExpect(jsonPath("$.departmentId").value(devTeamId))
                .andExpect(jsonPath("$.gradeId").value(staffGradeId));
        get(tenant, "/hr/employees?status=ON_LEAVE").andExpect(jsonPath("$.totalElements").value(1));

        long back = createAppointment(tenant, "2026-01-01", "75", "복직");
        saveItem(tenant, back, """
                {"employeeId": %d}
                """.formatted(employeeId)).andExpect(status().isOk());
        confirm(tenant, back).andExpect(status().isOk());
        get(tenant, "/hr/employees/" + employeeId).andExpect(jsonPath("$.status").value("ACTIVE"));

        // 확정취소는 역순으로: 복직 취소 → 다시 휴직, 휴직 취소 → 재직
        cancel(tenant, back).andExpect(status().isNoContent());
        get(tenant, "/hr/employees/" + employeeId).andExpect(jsonPath("$.status").value("ON_LEAVE"));
        cancel(tenant, leave).andExpect(status().isNoContent());
        get(tenant, "/hr/employees/" + employeeId).andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    @DisplayName("퇴직: 개인정보·가족사항 정리, 기본 목록에서 빠짐, 확정취소·이후 발령 불가")
    void resign() throws Exception {
        createCodeGroup(tenant, "FAMILY_RELATION", "가족관계");
        createCodes(tenant, "FAMILY_RELATION", new String[]{"10", "배우자"});
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);
        put(tenant, "/hr/employees/" + employeeId + "/personal", """
                {"gender": "M", "birthDate": "1990-01-01", "mobile": "010-0000-0000", "emergencyPhone": "010-0000-0001",
                 "email": "test@example.com", "zipCode": "00000", "address": "가상시 가상구", "addressDetail": "1층",
                 "marriedYn": true, "extensionNo": "1234", "duty": "개발"}
                """).andExpect(status().isOk());
        post(tenant, "/hr/employees/" + employeeId + "/families/batch", batch("""
                {"relationCode": "10", "name": "김배우"}
                """)).andExpect(status().isNoContent());

        long resign = createAppointment(tenant, "2026-06-30", "80", "의원퇴직");
        saveItem(tenant, resign, """
                {"employeeId": %d, "remark": "퇴직(의원퇴직) 발령을 명함"}
                """.formatted(employeeId)).andExpect(status().isOk());
        confirm(tenant, resign).andExpect(status().isOk());
        assertEquals(0, currentAssignmentCount(employeeId)); // 소속은 모두 끝남

        get(tenant, "/hr/employees/" + employeeId)
                .andExpect(jsonPath("$.status").value("RESIGNED"))
                .andExpect(jsonPath("$.resignDate").value("2026-06-30"))
                .andExpect(jsonPath("$.empNo").value("000101"))
                .andExpect(jsonPath("$.name").value("홍길동"))
                // 개인정보는 모두 비운다
                .andExpect(jsonPath("$.gender").value(nullValue()))
                .andExpect(jsonPath("$.birthDate").value(nullValue()))
                .andExpect(jsonPath("$.mobile").value(nullValue()))
                .andExpect(jsonPath("$.emergencyPhone").value(nullValue()))
                .andExpect(jsonPath("$.email").value(nullValue()))
                .andExpect(jsonPath("$.zipCode").value(nullValue()))
                .andExpect(jsonPath("$.address").value(nullValue()))
                .andExpect(jsonPath("$.addressDetail").value(nullValue()))
                .andExpect(jsonPath("$.marriedYn").value(nullValue()))
                // 회사 업무 정보는 남긴다
                .andExpect(jsonPath("$.extensionNo").value("1234"))
                .andExpect(jsonPath("$.duty").value("개발"))
                // 소속은 모두 종료 → 현재 부서 없음
                .andExpect(jsonPath("$.departmentId").value(nullValue()));
        get(tenant, "/hr/employees/" + employeeId + "/families").andExpect(jsonPath("$.length()").value(0));
        get(tenant, "/hr/employees").andExpect(jsonPath("$.totalElements").value(0));
        get(tenant, "/hr/employees?status=RESIGNED").andExpect(jsonPath("$.totalElements").value(1));
        // 인사정보 재직상태 '전체' = 재직·휴직 + 퇴사자 (여기선 휴직자 없음). 기본(파라미터 없음)은 퇴사자 제외, status 가 있으면 status 우선
        createEmployee(tenant, "000102", "김재직", devTeamId, null, staffGradeId);
        get(tenant, "/hr/employees?includeResigned=true").andExpect(jsonPath("$.totalElements").value(2));
        get(tenant, "/hr/employees").andExpect(jsonPath("$.totalElements").value(1));
        get(tenant, "/hr/employees?status=ACTIVE&includeResigned=true").andExpect(jsonPath("$.totalElements").value(1));

        cancel(tenant, resign).andExpect(status().isBadRequest());
        long another = createAppointment(tenant, "2026-07-01", "30", "전보");
        saveItem(tenant, another, """
                {"employeeId": %d}
                """.formatted(employeeId)).andExpect(status().isBadRequest());
        put(tenant, "/hr/employees/" + employeeId + "/personal", """
                {"mobile": "010-0000-0000"}
                """).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("규칙 위반 → 400 (실패하면 아무것도 반영되지 않음), 없는 발령 → 404")
    void rules() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);

        long empty = createAppointment(tenant, "2025-01-01", "30", "빈 발령");
        confirm(tenant, empty).andExpect(status().isBadRequest());

        // 같은 직원 두 번
        saveItem(tenant, empty, """
                {"employeeId": %d}, {"employeeId": %d}
                """.formatted(employeeId, employeeId)).andExpect(status().isBadRequest());

        // 발령일이 현재 소속 시작일(입사일) 이전 → 확정 실패, 직원·발령 그대로
        long early = createAppointment(tenant, "2024-01-01", "30", "잘못된 날짜");
        saveItem(tenant, early, """
                {"employeeId": %d, "targetDepartmentId": %d, "targetGradeId": %d}
                """.formatted(employeeId, planTeamId, seniorGradeId)).andExpect(status().isOk());
        confirm(tenant, early).andExpect(status().isBadRequest());
        get(tenant, "/hr/employees/" + employeeId)
                .andExpect(jsonPath("$.departmentName").value("개발팀"))
                .andExpect(jsonPath("$.gradeName").value("사원"));
        get(tenant, "/hr/appointments?from=2024-01-01&to=2024-01-31").andExpect(jsonPath("$[0].status").value("DRAFT"));

        // 없는 발령구분, 휴직 중이 아닌데 복직
        post(tenant, URL + "/batch", batch("""
                {"appointmentDate": "2025-01-01", "appointmentTypeCode": "99", "title": "없는 구분"}
                """)).andExpect(status().isBadRequest());
        long back = createAppointment(tenant, "2025-05-01", "75", "복직");
        saveItem(tenant, back, """
                {"employeeId": %d}
                """.formatted(employeeId)).andExpect(status().isOk());
        confirm(tenant, back).andExpect(status().isBadRequest());

        get(tenant, "/hr/appointments/999999/items").andExpect(status().isNotFound());
        confirm(tenant, 999999).andExpect(status().isNotFound());

        // 작성중 발령 삭제(물리삭제) → 목록에서 빠짐
        post(tenant, URL + "/batch", batch("", back)).andExpect(status().isOk());
        get(tenant, "/hr/appointments?from=2025-05-01&to=2025-05-31").andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("채용: 다음 사번 = 최대값+1 → 저장(직원 아직 없음) → 확정하면 주발령정보대로 직원 생성 → 확정취소하면 직원 삭제")
    void hireConfirmAndCancel() throws Exception {
        createEmployee(tenant, "000105", "기존직원", devTeamId, null, staffGradeId);
        get(tenant, "/hr/appointments/next-emp-no").andExpect(jsonPath("$.empNo").value("000106"));

        long hire = createAppointment(tenant, "2025-03-02", "A0", "신입 채용");
        saveItem(tenant, hire, """
                {"empNo": "000106", "name": "신입사원", "hireDate": "2025-03-02",
                 "targetDepartmentId": %d, "targetPositionId": %d, "targetGradeId": %d}
                """.formatted(planTeamId, leaderId, staffGradeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].employeeId").value(nullValue()))
                .andExpect(jsonPath("$[0].empNo").value("000106"))
                .andExpect(jsonPath("$[0].employeeName").value("신입사원"))
                .andExpect(jsonPath("$[0].targetDepartmentName").value("기획팀"));
        // 확정 전 채용 대상자의 사번도 '사용 중' → 다음 사번은 그다음
        get(tenant, "/hr/appointments/next-emp-no").andExpect(jsonPath("$.empNo").value("000107"));
        get(tenant, "/hr/employees?keyword=신입사원").andExpect(jsonPath("$.totalElements").value(0));

        confirm(tenant, hire).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        long hiredId = readLong(get(tenant, "/hr/appointments/" + hire + "/items")
                .andExpect(jsonPath("$[0].empNo").value("000106")), "$[0].employeeId");
        get(tenant, "/hr/employees/" + hiredId)
                .andExpect(jsonPath("$.name").value("신입사원"))
                .andExpect(jsonPath("$.hireDate").value("2025-03-02"))
                .andExpect(jsonPath("$.departmentName").value("기획팀"))
                .andExpect(jsonPath("$.positionName").value("팀장"))
                .andExpect(jsonPath("$.gradeName").value("사원"));
        get(tenant, "/hr/employees/" + hiredId + "/histories")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].appointmentId").value(hire));

        cancel(tenant, hire).andExpect(status().isNoContent());
        get(tenant, "/hr/employees/" + hiredId).andExpect(status().isNotFound());
        get(tenant, "/hr/appointments/" + hire + "/items")
                .andExpect(jsonPath("$[0].employeeId").value(nullValue()))
                .andExpect(jsonPath("$[0].employeeName").value("신입사원"));
        // 다시 확정할 수 있다
        confirm(tenant, hire).andExpect(status().isOk());
    }

    @Test
    @DisplayName("채용 확정취소: 그 직원에게 가족 등 기록이나 다른 발령이 있으면 막는다")
    void hireCancelBlockedByOtherData() throws Exception {
        createCodeGroup(tenant, "FAMILY_RELATION", "가족관계");
        createCodes(tenant, "FAMILY_RELATION", new String[]{"10", "배우자"});
        long hire = createAppointment(tenant, "2025-03-02", "A0", "채용");
        saveItem(tenant, hire, """
                {"empNo": "000001", "name": "신입", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(devTeamId)).andExpect(status().isOk());
        confirm(tenant, hire).andExpect(status().isOk());
        long hiredId = readLong(get(tenant, "/hr/appointments/" + hire + "/items"), "$[0].employeeId");

        post(tenant, "/hr/employees/" + hiredId + "/families/batch", batch("""
                {"relationCode": "10", "name": "김배우"}
                """)).andExpect(status().isNoContent());
        cancel(tenant, hire).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("가족사항")));

        long transfer = createAppointment(tenant, "2025-04-01", "30", "전보");
        saveItem(tenant, transfer, """
                {"employeeId": %d, "targetDepartmentId": %d}
                """.formatted(hiredId, planTeamId)).andExpect(status().isOk());
        cancel(tenant, hire).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("다른 발령")));
        get(tenant, "/hr/employees/" + hiredId).andExpect(status().isOk());
    }

    @Test
    @DisplayName("채용 확정취소: 초대 수락으로 로그인 계정이 연결된 직원이면 막는다")
    void hireCancelBlockedByLinkedAccount() throws Exception {
        long hire = createAppointment(tenant, "2025-03-02", "A0", "채용");
        saveItem(tenant, hire, """
                {"empNo": "000001", "name": "신입", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(devTeamId)).andExpect(status().isOk());
        confirm(tenant, hire).andExpect(status().isOk());
        long hiredId = readLong(get(tenant, "/hr/appointments/" + hire + "/items"), "$[0].employeeId");
        put(tenant, "/internal/hr/employees/" + hiredId + "/user-id", "{\"userId\": \"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isOk());

        cancel(tenant, hire).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("계정 연결")));
        get(tenant, "/hr/employees/" + hiredId).andExpect(status().isOk());
    }

    @Test
    @DisplayName("채용 확정취소: 부서장으로 지정된 직원이면 막는다")
    void hireCancelBlockedByDepartmentHead() throws Exception {
        long hire = createAppointment(tenant, "2025-03-02", "A0", "채용");
        saveItem(tenant, hire, """
                {"empNo": "000001", "name": "신입", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(devTeamId)).andExpect(status().isOk());
        confirm(tenant, hire).andExpect(status().isOk());
        long hiredId = readLong(get(tenant, "/hr/appointments/" + hire + "/items"), "$[0].employeeId");
        // 부서장 지정은 조직도 확정으로 하는데, 여기서는 막는 검사만 보려고 DB 에 바로 넣는다
        jdbcTemplate.update("UPDATE departments SET head_employee_id = ? WHERE tenant_id = ? AND id = ?", hiredId, tenant, devTeamId);

        cancel(tenant, hire).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("부서장 지정")));
        get(tenant, "/hr/employees/" + hiredId).andExpect(status().isOk());
    }

    @Test
    @DisplayName("채용 대상자 검사: 성명·발령부서 필수, 사번 중복 불가, 대상자가 있으면 채용↔다른 발령구분 변경 불가, 다른 발령은 사원 필수")
    void hireValidation() throws Exception {
        createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);
        long hire = createAppointment(tenant, "2025-03-02", "A0", "채용");
        saveItem(tenant, hire, """
                {"empNo": "000102", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(devTeamId)).andExpect(status().isBadRequest());
        saveItem(tenant, hire, """
                {"empNo": "000102", "name": "신입", "hireDate": "2025-03-02"}
                """).andExpect(status().isBadRequest());
        saveItem(tenant, hire, """
                {"empNo": "000101", "name": "신입", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(devTeamId)).andExpect(status().isBadRequest());
        // 한 번 저장에 같은 사번 두 행 → 저장 전에 막는다 (PostgreSQL 에서도 같은 400 안내)
        post(tenant, URL + "/" + hire + "/items/batch", batch("""
                {"empNo": "000103", "name": "신입1", "hireDate": "2025-03-02", "targetDepartmentId": %d},
                {"empNo": "000103", "name": "신입2", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(devTeamId, devTeamId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("같은 사번이 두 번 들어 있습니다: 000103"));
        saveItem(tenant, hire, """
                {"empNo": "000102", "name": "신입", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(devTeamId)).andExpect(status().isOk());
        // 저장한 행을 그대로 다시 저장하는 건 자기 사번이라 통과
        long savedId = readLong(get(tenant, "/hr/appointments/" + hire + "/items"), "$[0].id");
        saveItem(tenant, hire, """
                {"id": %d, "empNo": "000102", "name": "신입", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(savedId, devTeamId)).andExpect(status().isOk());
        // 저장된 행의 사번은 바꿀 수 없다 (맞바꾸기·옛 사번 재사용이 PostgreSQL 인덱스에 걸리지 않게)
        saveItem(tenant, hire, """
                {"id": %d, "empNo": "000109", "name": "신입", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(savedId, devTeamId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(startsWith("저장된 채용 대상자의 사번은 바꿀 수 없습니다: 000102")));
        // 다른 작성중 채용 발령이 받아 둔 사번 → 400, 어느 사번인지 안내
        long otherHire = createAppointment(tenant, "2025-03-02", "A0", "채용2");
        saveItem(tenant, otherHire, """
                {"empNo": "000102", "name": "다른신입", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(devTeamId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(startsWith("이미 사용 중인 사번입니다: 000102")));

        // 등록된 발령은 작성중이어도 발령명만 바꿀 수 있다 (발령구분·발령일자 변경 400)
        post(tenant, URL + "/batch", batch("""
                {"id": %d, "appointmentDate": "2025-03-02", "appointmentTypeCode": "30", "title": "채용"}
                """.formatted(hire)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(startsWith("발령구분·발령일자는 등록 후 바꿀 수 없습니다.")));
        post(tenant, URL + "/batch", batch("""
                {"id": %d, "appointmentDate": "2025-03-03", "appointmentTypeCode": "A0", "title": "채용"}
                """.formatted(hire))).andExpect(status().isBadRequest());
        post(tenant, URL + "/batch", batch("""
                {"id": %d, "appointmentDate": "2025-03-02", "appointmentTypeCode": "A0", "title": "채용 이름변경"}
                """.formatted(hire)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("채용 이름변경"));

        long transfer = createAppointment(tenant, "2025-03-02", "30", "전보");
        saveItem(tenant, transfer, """
                {"targetDepartmentId": %d}
                """.formatted(planTeamId)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("확정 뒤 발령구분 참조1 이 HIRE 로 바뀌어도, 전보 발령은 확정 때 저장한 방식(GENERAL)으로 확정취소 → 기존 직원을 지우지 않는다")
    void cancelDoesNotDeleteWhenRef1ChangedToHire() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);
        long transfer = createAppointment(tenant, "2025-01-01", "30", "전보");
        saveItem(tenant, transfer, """
                {"employeeId": %d, "targetDepartmentId": %d}
                """.formatted(employeeId, planTeamId)).andExpect(status().isOk());
        confirm(tenant, transfer).andExpect(status().isOk());

        long codeId = idOf(get(tenant, "/hr/common-codes?groupCodes=APPOINTMENT_TYPE&useYn=ALL"), "code", "30");
        post(tenant, "/hr/common-code-groups/APPOINTMENT_TYPE/codes/batch", batch("""
                {"id": %d, "code": "30", "name": "전보", "ref1": "HIRE", "useYn": true}
                """.formatted(codeId))).andExpect(status().isNoContent());

        cancel(tenant, transfer).andExpect(status().isNoContent());
        get(tenant, "/hr/employees/" + employeeId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departmentName").value("개발팀"));
    }

    @Test
    @DisplayName("확정취소는 확정 때 저장한 처리 방식대로: 채용 확정 뒤 참조1 이 GENERAL 로 바뀌어도 채용 취소(직원 삭제)로 처리")
    void cancelUsesKindStoredAtConfirm() throws Exception {
        long hire = createAppointment(tenant, "2025-03-02", "A0", "채용");
        saveItem(tenant, hire, """
                {"empNo": "000001", "name": "신입", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(devTeamId)).andExpect(status().isOk());
        confirm(tenant, hire).andExpect(status().isOk()).andExpect(jsonPath("$.confirmedKind").value("HIRE"));
        long hiredId = readLong(get(tenant, "/hr/appointments/" + hire + "/items"), "$[0].employeeId");

        long codeId = idOf(get(tenant, "/hr/common-codes?groupCodes=APPOINTMENT_TYPE&useYn=ALL"), "code", "A0");
        post(tenant, "/hr/common-code-groups/APPOINTMENT_TYPE/codes/batch", batch("""
                {"id": %d, "code": "A0", "name": "채용", "ref1": "GENERAL", "useYn": true}
                """.formatted(codeId))).andExpect(status().isNoContent());

        cancel(tenant, hire).andExpect(status().isNoContent());
        get(tenant, "/hr/employees/" + hiredId).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("작성중 채용 발령의 참조1 이 GENERAL 로 바뀌면, 채용 대상자 행이라 확정을 거부한다")
    void confirmRejectsWhenKindDoesNotMatchRows() throws Exception {
        long hire = createAppointment(tenant, "2025-03-02", "A0", "채용");
        saveItem(tenant, hire, """
                {"empNo": "000001", "name": "신입", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(devTeamId)).andExpect(status().isOk());
        long codeId = idOf(get(tenant, "/hr/common-codes?groupCodes=APPOINTMENT_TYPE&useYn=ALL"), "code", "A0");
        post(tenant, "/hr/common-code-groups/APPOINTMENT_TYPE/codes/batch", batch("""
                {"id": %d, "code": "A0", "name": "채용", "ref1": "GENERAL", "useYn": true}
                """.formatted(codeId))).andExpect(status().isNoContent());

        confirm(tenant, hire).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("처리 방식")));
        get(tenant, "/hr/appointments?from=2025-03-01&to=2025-03-31")
                .andExpect(jsonPath("$[0].status").value("DRAFT"))
                .andExpect(jsonPath("$[0].confirmedKind").value(nullValue()));
    }

    @Test
    @DisplayName("채용 테넌트 격리: 다음 사번은 자기 회사 사번만 보고, B 회사는 A 회사 채용 발령을 확정·취소할 수 없다")
    void hireTenantIsolation() throws Exception {
        createEmployee(tenant, "000500", "A직원", devTeamId, null, staffGradeId);
        long hire = createAppointment(tenant, "2025-03-02", "A0", "A 채용");
        saveItem(tenant, hire, """
                {"empNo": "000501", "name": "A신입", "hireDate": "2025-03-02", "targetDepartmentId": %d}
                """.formatted(devTeamId)).andExpect(status().isOk());

        UUID tenantB = newTenant();
        createAppointmentTypes(tenantB);
        get(tenantB, "/hr/appointments/next-emp-no").andExpect(jsonPath("$.empNo").value("000001"));
        confirm(tenantB, hire).andExpect(status().isNotFound());
        confirm(tenant, hire).andExpect(status().isOk());
        cancel(tenantB, hire).andExpect(status().isNotFound());
        get(tenant, "/hr/appointments/next-emp-no").andExpect(jsonPath("$.empNo").value("000502"));
    }

    @Test
    @DisplayName("테넌트 격리: B 회사는 A 회사 발령을 보거나 확정할 수 없고, A 회사 직원을 발령 대상으로 넣을 수 없다")
    void tenantIsolation() throws Exception {
        long employeeOfA = createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);
        long appointmentOfA = createAppointment(tenant, "2025-01-01", "30", "A 전보");
        saveItem(tenant, appointmentOfA, """
                {"employeeId": %d, "targetDepartmentId": %d}
                """.formatted(employeeOfA, planTeamId)).andExpect(status().isOk());

        UUID tenantB = newTenant();
        createAppointmentTypes(tenantB);
        get(tenantB, "/hr/appointments?from=2025-01-01&to=2025-12-31").andExpect(jsonPath("$.length()").value(0));
        get(tenantB, "/hr/appointments/" + appointmentOfA + "/items").andExpect(status().isNotFound());
        confirm(tenantB, appointmentOfA).andExpect(status().isNotFound());
        saveItem(tenantB, appointmentOfA, """
                {"employeeId": %d}
                """.formatted(employeeOfA)).andExpect(status().isNotFound());
        get(tenantB, "/hr/employees/" + employeeOfA + "/appointments").andExpect(status().isNotFound());

        long appointmentOfB = createAppointment(tenantB, "2025-01-01", "30", "B 전보");
        saveItem(tenantB, appointmentOfB, """
                {"employeeId": %d}
                """.formatted(employeeOfA)).andExpect(status().isNotFound());

        get(tenant, "/hr/appointments/" + appointmentOfA + "/items").andExpect(jsonPath("$.length()").value(1));
    }

    @Autowired
    private AppointmentService appointmentService;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("동시 확정: 같은 발령을 두 번 동시에 확정하면 두 번째는 첫 확정이 끝날 때까지 기다렸다가 거절된다")
    void concurrentConfirmIsRejected() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);
        long appointmentId = createAppointment(tenant, "2025-01-01", "30", "정기 전보");
        saveItem(tenant, appointmentId, """
                {"employeeId": %d, "targetDepartmentId": %d}
                """.formatted(employeeId, planTeamId)).andExpect(status().isOk());

        CountDownLatch confirmed = new CountDownLatch(1);
        AtomicReference<Throwable> firstError = new AtomicReference<>();
        Thread first = new Thread(() -> TenantContext.runAs(tenant, () ->
                new TransactionTemplate(transactionManager).executeWithoutResult(s -> {
                    appointmentService.confirm(appointmentId);
                    confirmed.countDown();
                    try {
                        Thread.sleep(300); // 커밋 전: 이 사이 두 번째 확정이 들어온다 (H2 잠금 대기 한도보다 충분히 짧게)
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                })));
        first.setUncaughtExceptionHandler((t, e) -> firstError.set(e));
        first.start();
        assertTrue(confirmed.await(10, TimeUnit.SECONDS), "첫 확정이 끝나지 않음: " + firstError.get());

        confirm(tenant, appointmentId).andExpect(status().isBadRequest());
        first.join(10_000);
        assertFalse(first.isAlive(), "첫 확정 스레드가 끝나지 않음");
        assertNull(firstError.get(), "첫 확정 실패");

        // 이력은 입사 + 발령 1건뿐 (두 번 확정되면 발령 이력이 2건)
        get(tenant, "/hr/employees/" + employeeId + "/histories").andExpect(jsonPath("$.length()").value(2));
        cancel(tenant, appointmentId).andExpect(status().isNoContent());
        get(tenant, "/hr/employees/" + employeeId).andExpect(jsonPath("$.departmentName").value("개발팀"));
        assertEquals(1, currentMainCount(employeeId));
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** 끝나지 않은 소속 수 (화면 API 는 주소속 1건만 보여 줘서 DB 로 센다) */
    private int currentAssignmentCount(long employeeId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM employee_assignments WHERE tenant_id = ? AND employee_id = ? AND end_date IS NULL",
                Integer.class, tenant, employeeId);
    }

    private int currentMainCount(long employeeId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM employee_assignments WHERE tenant_id = ? AND employee_id = ? AND end_date IS NULL AND assign_type = 'MAIN'",
                Integer.class, tenant, employeeId);
    }
}

package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeCreateRequest;
import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import com.goodlifecoder.groupware.hr.support.TestTenantConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EmployeeApiTest extends ApiTestSupport {

    private static final String URL = "/hr/employees";

    private UUID tenant;
    private long devTeamId;
    private long planTeamId;
    private long leaderId;
    private long staffGradeId;
    private long devJobId;

    @BeforeEach
    void setUpOrganization() throws Exception {
        tenant = newTenant();
        long hqId = createDepartment(tenant, "D100", "기술본부", null);
        devTeamId = createDepartment(tenant, "D110", "개발팀", hqId);
        planTeamId = createDepartment(tenant, "D120", "기획팀", hqId);
        leaderId = createPosition(tenant, "P40", "팀장");
        staffGradeId = createGrade(tenant, "G10", "사원");
        devJobId = createJob(tenant, "J10", "개발");
        createCodeGroup(tenant, "EMPLOYMENT_TYPE", "직원구분");
        createCodes(tenant, "EMPLOYMENT_TYPE", new String[]{"10", "임원"}, new String[]{"20", "정규직"});
        createCodeGroup(tenant, "EDUCATION_LEVEL", "최종학력");
        createCodes(tenant, "EDUCATION_LEVEL", new String[]{"30", "대졸"});
    }

    @Test
    @DisplayName("직원 등록(채용 확정이 씀) → 주소속(MAIN) 1건 + 입사(HIRE) 이력 1건")
    void registerEmployee() throws Exception {
        long employeeId = createEmployee(tenant, new EmployeeCreateRequest("000101", "홍길동", LocalDate.of(2024, 3, 4),
                devTeamId, leaderId, staffGradeId, devJobId, "20", null, null, null));
        get(tenant, URL + "/" + employeeId)
                .andExpect(jsonPath("$.empNo").value("000101"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.departmentName").value("개발팀"))
                .andExpect(jsonPath("$.positionName").value("팀장"))
                .andExpect(jsonPath("$.gradeName").value("사원"))
                .andExpect(jsonPath("$.jobName").value("개발"))
                .andExpect(jsonPath("$.employmentTypeCode").value("20"));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM employee_assignments WHERE tenant_id = ? AND employee_id = ? AND assign_type = 'MAIN'",
                Integer.class, tenant, employeeId));

        get(tenant, URL + "/" + employeeId + "/histories")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].historyType").value("HIRE"))
                .andExpect(jsonPath("$[0].afterName").value("개발팀 / 팀장"));
    }

    @Test
    @DisplayName("목록·사번 팝업 조회: 사번/성명 검색, 부서, 근무형태, 페이징")
    void listEmployees() throws Exception {
        createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);
        createEmployee(tenant, "000102", "김철수", devTeamId, null, staffGradeId);
        createEmployee(tenant, new EmployeeCreateRequest("000103", "이영희", LocalDate.of(2024, 3, 4),
                planTeamId, null, staffGradeId, null, "10", null, null, null));

        get(tenant, URL)
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].empNo").value("000101"))
                .andExpect(jsonPath("$.content[0].departmentName").value("개발팀"));
        get(tenant, URL + "?keyword=영희").andExpect(jsonPath("$.content[0].empNo").value("000103"));
        get(tenant, URL + "?keyword=000102").andExpect(jsonPath("$.content[0].name").value("김철수"));
        get(tenant, URL + "?departmentId=" + devTeamId).andExpect(jsonPath("$.totalElements").value(2));
        get(tenant, URL + "?employmentTypeCode=10").andExpect(jsonPath("$.totalElements").value(1));
        get(tenant, URL + "?page=1&size=2")
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    @DisplayName("인적사항 저장")
    void savePersonal() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);

        put(tenant, URL + "/" + employeeId + "/personal", """
                {"nameEn": "Hong Gildong", "nameHanja": "洪吉童", "gender": "M", "birthDate": "1990-05-01",
                 "calendarType": "SOLAR", "educationLevelCode": "30", "mobile": "010-1234-5678",
                 "email": "hong@example.com", "zipCode": "04500", "address": "서울시 중구", "marriedYn": true,
                 "extensionNo": "1234", "duty": "백엔드 개발"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nameEn").value("Hong Gildong"))
                .andExpect(jsonPath("$.mobile").value("010-1234-5678"))
                .andExpect(jsonPath("$.marriedYn").value(true))
                .andExpect(jsonPath("$.duty").value("백엔드 개발"));

    }

    @Test
    @DisplayName("사진 등록·보기: 이미지가 아닌 파일 400, 다른 회사 사진은 404")
    void profileImage() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, null);
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 1, 2, 3};

        get(tenant, URL + "/" + employeeId + "/profile-image").andExpect(status().isNotFound()); // 아직 없음
        String firstKey = JsonPath.read(uploadPhoto(tenant, employeeId, png).andExpect(status().isOk())
                .andExpect(jsonPath("$.profileImageKey").value(startsWith(tenant + "/profile/")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.profileImageKey");
        get(tenant, URL + "/" + employeeId + "/profile-image")
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(png));

        // 사진을 바꾸면 옛 파일은 지워진다
        Path firstFile = Path.of(storageDir).toAbsolutePath().resolve(firstKey);
        assertTrue(Files.exists(firstFile));
        byte[] png2 = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 4, 5, 6};
        uploadPhoto(tenant, employeeId, png2).andExpect(status().isOk());
        assertFalse(Files.exists(firstFile), "옛 사진 파일이 남아 있음: " + firstFile);
        get(tenant, URL + "/" + employeeId + "/profile-image").andExpect(content().bytes(png2));

        // 확장자를 .png 로 바꾼 텍스트 파일 → 내용으로 판단해 거절
        uploadPhoto(tenant, employeeId, "<html>".getBytes()).andExpect(status().isBadRequest());

        UUID tenantB = newTenant();
        get(tenantB, URL + "/" + employeeId + "/profile-image").andExpect(status().isNotFound());
        uploadPhoto(tenantB, employeeId, png).andExpect(status().isNotFound());
    }

    @Value("${hr.storage.dir}")
    private String storageDir;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("동시 저장: 사진 업로드 전에 읽은 인적사항 저장이 새 사진 키를 덮지 않는다")
    void staleSaveKeepsNewProfileImage() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, null);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        TransactionTemplate otherTx = new TransactionTemplate(transactionManager);
        otherTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        tx.executeWithoutResult(s -> {
            Employee stale = employeeRepository.findByIdAndTenantId(employeeId, tenant).orElseThrow();
            // 그 사이 다른 요청이 사진을 바꾸고 먼저 커밋
            otherTx.executeWithoutResult(s2 -> employeeRepository.findByIdAndTenantId(employeeId, tenant)
                    .orElseThrow().changeProfileImage("new-key"));
            stale.updatePersonal("Hong", null, null, null, null, EmployeePersonalInfo.empty());
        });

        get(tenant, URL + "/" + employeeId)
                .andExpect(jsonPath("$.nameEn").value("Hong"))
                .andExpect(jsonPath("$.profileImageKey").value("new-key"));
    }

    @Autowired
    private EmployeeService employeeService;
    @Autowired
    private EmployeePersonnelService personnelService;

    @Test
    @DisplayName("동시 처리: 퇴사 확정 중에 올린 사진은 퇴사가 끝날 때까지 기다렸다가 거절된다 (퇴사자에게 사진이 남지 않음)")
    void photoUploadDuringResignIsRejected() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, null);
        CountDownLatch locked = new CountDownLatch(1);
        AtomicReference<Throwable> resignError = new AtomicReference<>();
        Thread resign = new Thread(() -> TenantContext.runAs(tenant, () ->
                new TransactionTemplate(transactionManager).executeWithoutResult(s -> {
                    Employee employee = employeeService.lockEmployee(employeeId);
                    locked.countDown();
                    sleep(200); // 이 사이 사진 업로드가 들어온다 (H2 잠금 대기 한도보다 충분히 짧게)
                    personnelService.resign(employee, LocalDate.now(), HistoryContext.none());
                })));
        resign.setUncaughtExceptionHandler((t, e) -> resignError.set(e));
        resign.start();
        assertTrue(locked.await(10, TimeUnit.SECONDS), "퇴사 쪽이 잠금을 못 잡음: " + resignError.get());

        MockMultipartFile png = new MockMultipartFile("file", "photo.png", "image/png",
                new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 1});
        TenantContext.runAs(tenant, () -> assertThrows(BusinessException.class,
                () -> employeeService.changeProfileImage(employeeId, png)));
        resign.join(10_000);
        assertFalse(resign.isAlive(), "퇴사 스레드가 끝나지 않음");
        assertNull(resignError.get(), "퇴사 처리 실패");

        get(tenant, URL + "/" + employeeId)
                .andExpect(jsonPath("$.status").value("RESIGNED"))
                .andExpect(jsonPath("$.profileImageKey").doesNotExist());
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("계정 연결 DB 규칙: 한 회원 두 직원 연결 불가(UNIQUE), 퇴사하면 연결 해제 → 다른 직원에 다시 연결 가능")
    void userLinkUniqueAndResign() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, leaderId, staffGradeId);
        long otherId = createEmployee(tenant, "000102", "김철수", devTeamId, null, staffGradeId);
        UUID userId = UUID.randomUUID();
        // 연결 API(registerInvitedUser 테스트)의 검사를 거치지 않고 DB 에 직접 넣어 UNIQUE·퇴사 시 해제 자체를 확인한다
        jdbcTemplate.update("UPDATE employees SET user_id = ? WHERE tenant_id = ? AND id = ?", userId, tenant, employeeId);
        myIdAs(tenant, userId).andExpect(jsonPath("$.id").value(employeeId));

        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update("UPDATE employees SET user_id = ? WHERE tenant_id = ? AND id = ?", userId, tenant, otherId));

        TenantContext.runAs(tenant, () -> new TransactionTemplate(transactionManager).executeWithoutResult(s ->
                personnelService.resign(employeeService.lockEmployee(employeeId), LocalDate.now(), HistoryContext.none())));
        myIdAs(tenant, userId).andExpect(status().isNotFound());
        jdbcTemplate.update("UPDATE employees SET user_id = ? WHERE tenant_id = ? AND id = ?", userId, tenant, otherId); // 재입사처럼 다른 직원에 다시 연결
        myIdAs(tenant, userId).andExpect(jsonPath("$.id").value(otherId));
    }

    @Test
    @DisplayName("초대 직원 등록: 비어 있으면 연결, 같은 계정 재시도 200, 다른 계정·이미 쓰는 계정·퇴사자 409, 없는 직원·다른 회사 404, userId 없으면 400")
    void registerInvitedUser() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, leaderId, staffGradeId);
        long otherId = createEmployee(tenant, "000102", "김철수", devTeamId, null, staffGradeId);
        UUID userId = UUID.randomUUID();
        String url = "/internal/hr/invited-members/employees/%d/user-id";
        String body = "{\"userId\": \"" + userId + "\"}";

        put(tenant, url.formatted(employeeId), body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(employeeId))
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.updatedAt").exists());
        put(tenant, url.formatted(employeeId), body).andExpect(status().isOk()); // 수락 처리 재시도

        put(tenant, url.formatted(employeeId), "{\"userId\": \"" + UUID.randomUUID() + "\"}").andExpect(status().isConflict());
        put(tenant, url.formatted(otherId), body).andExpect(status().isConflict());
        put(tenant, url.formatted(999999), body).andExpect(status().isNotFound());
        put(newTenant(), url.formatted(otherId), body).andExpect(status().isNotFound());
        put(tenant, url.formatted(otherId), "{}").andExpect(status().isBadRequest());

        TenantContext.runAs(tenant, () -> new TransactionTemplate(transactionManager).executeWithoutResult(s ->
                personnelService.resign(employeeService.lockEmployee(otherId), LocalDate.now(), HistoryContext.none())));
        put(tenant, url.formatted(otherId), "{\"userId\": \"" + UUID.randomUUID() + "\"}").andExpect(status().isConflict());

        // 퇴사자 행에 연결이 남아 있어도(기존 데이터·수동 수정) 재입사 직원에는 연결된다
        UUID leftover = UUID.randomUUID();
        jdbcTemplate.update("UPDATE employees SET user_id = ? WHERE tenant_id = ? AND id = ?", leftover, tenant, otherId);
        long rehiredId = createEmployee(tenant, "000103", "김철수", devTeamId, null, staffGradeId);
        put(tenant, url.formatted(rehiredId), "{\"userId\": \"" + leftover + "\"}").andExpect(status().isOk());

        // 퇴사자에 남은 연결과 같은 계정으로 다시 와도 재시도 성공(200)으로 보지 않는다
        UUID stale = UUID.randomUUID();
        jdbcTemplate.update("UPDATE employees SET user_id = ? WHERE tenant_id = ? AND id = ?", stale, tenant, otherId);
        put(tenant, url.formatted(otherId), "{\"userId\": \"" + stale + "\"}").andExpect(status().isConflict());
    }

    @Test
    @DisplayName("직원용 직원 찾기: 이름·부서·직위·내선만, 휴대폰·이메일 없음, 퇴사자·다른 회사 제외, 부서·이름 검색")
    void directory() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, leaderId, staffGradeId);
        long resignedId = createEmployee(tenant, "000102", "김철수", planTeamId, null, staffGradeId);
        jdbcTemplate.update("UPDATE employees SET mobile = '010-0000-0000', email = 'a@example.com', extension_no = '1234' WHERE tenant_id = ? AND id = ?",
                tenant, employeeId);
        TenantContext.runAs(tenant, () -> new TransactionTemplate(transactionManager).executeWithoutResult(s ->
                personnelService.resign(employeeService.lockEmployee(resignedId), LocalDate.now(), HistoryContext.none())));
        String url = "/hr/employees/directory";

        get(tenant, url)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(employeeId))
                .andExpect(jsonPath("$.content[0].departmentName").value("개발팀"))
                .andExpect(jsonPath("$.content[0].positionName").value("팀장"))
                .andExpect(jsonPath("$.content[0].extensionNo").value("1234"))
                .andExpect(jsonPath("$.content[0].mobile").doesNotExist())
                .andExpect(jsonPath("$.content[0].email").doesNotExist());
        get(tenant, url + "?keyword=홍길").andExpect(jsonPath("$.totalElements").value(1));
        get(tenant, url + "?departmentId=" + planTeamId).andExpect(jsonPath("$.totalElements").value(0));
        get(newTenant(), url).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    @DisplayName("내 직원 id: 토큰 sub 에 연결된 직원 id, 연결 없음·다른 회사 404, 로그인 정보 없으면 401")
    void myId() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, leaderId, staffGradeId);
        UUID userId = UUID.randomUUID();
        put(tenant, "/internal/hr/employees/" + employeeId + "/user-id", "{\"userId\": \"" + userId + "\"}")
                .andExpect(status().isOk());

        myIdAs(tenant, userId).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(employeeId));
        myIdAs(tenant, UUID.randomUUID()).andExpect(status().isNotFound());
        myIdAs(newTenant(), userId).andExpect(status().isNotFound());
        get(tenant, "/internal/hr/employees/me/id").andExpect(status().isUnauthorized());
    }

    private ResultActions myIdAs(UUID tenantId, UUID userId) throws Exception {
        return getAs("/internal/hr/employees/me/id", tenantId, userId);
    }

    private ResultActions getAs(String url, UUID tenantId, UUID userId) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.get(url)
                .header(TestTenantConfig.TENANT_HEADER, tenantId.toString())
                .header(TestTenantConfig.USER_HEADER, userId.toString()));
    }

    @Test
    @DisplayName("내 이름: 토큰 sub 에 연결된 직원 이름, 연결 없음·다른 회사 404, 로그인 정보 없으면 401")
    void myName() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, leaderId, staffGradeId);
        UUID userId = UUID.randomUUID();
        put(tenant, "/internal/hr/employees/" + employeeId + "/user-id", "{\"userId\": \"" + userId + "\"}")
                .andExpect(status().isOk());
        String url = "/hr/employees/me/name";

        getAs(url, tenant, userId).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("홍길동"));
        getAs(url, tenant, UUID.randomUUID()).andExpect(status().isNotFound());
        getAs(url, newTenant(), userId).andExpect(status().isNotFound());
        get(tenant, url).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("관리자 계정 연결: 비어 있으면 넣고 다른 계정이면 바꿈, 다른 직원이 쓰는 계정·퇴사자 409, 없는 직원·다른 회사 404, userId 없으면 400")
    void updateUserId() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, leaderId, staffGradeId);
        long otherId = createEmployee(tenant, "000102", "김철수", devTeamId, null, staffGradeId);
        String url = "/internal/hr/employees/%d/user-id";
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        put(tenant, url.formatted(employeeId), "{\"userId\": \"" + first + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(employeeId))
                .andExpect(jsonPath("$.userId").value(first.toString()))
                .andExpect(jsonPath("$.updatedAt").exists());
        put(tenant, url.formatted(employeeId), "{\"userId\": \"" + second + "\"}") // 다른 계정으로 바꿈
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(second.toString()));
        getAs("/internal/hr/employees/me/id", tenant, first).andExpect(status().isNotFound()); // 옛 계정은 끊김

        put(tenant, url.formatted(otherId), "{\"userId\": \"" + second + "\"}").andExpect(status().isConflict());
        put(tenant, url.formatted(999999), "{\"userId\": \"" + first + "\"}").andExpect(status().isNotFound());
        put(newTenant(), url.formatted(otherId), "{\"userId\": \"" + first + "\"}").andExpect(status().isNotFound());
        put(tenant, url.formatted(otherId), "{}").andExpect(status().isBadRequest());

        TenantContext.runAs(tenant, () -> new TransactionTemplate(transactionManager).executeWithoutResult(s ->
                personnelService.resign(employeeService.lockEmployee(otherId), LocalDate.now(), HistoryContext.none())));
        put(tenant, url.formatted(otherId), "{\"userId\": \"" + first + "\"}").andExpect(status().isConflict());
    }

    @Test
    @DisplayName("관리자 계정 연결 해제: userId 를 비움, 이미 비어 있어도 200, 없는 직원·다른 회사 404")
    void deleteUserId() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, leaderId, staffGradeId);
        UUID userId = UUID.randomUUID();
        String url = "/internal/hr/employees/%d/user-id";
        put(tenant, url.formatted(employeeId), "{\"userId\": \"" + userId + "\"}").andExpect(status().isOk());

        delete(tenant, url.formatted(employeeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(employeeId))
                .andExpect(jsonPath("$.userId").doesNotExist())
                .andExpect(jsonPath("$.updatedAt").exists());
        getAs("/internal/hr/employees/me/id", tenant, userId).andExpect(status().isNotFound());
        delete(tenant, url.formatted(employeeId)).andExpect(status().isOk());
        delete(tenant, url.formatted(999999)).andExpect(status().isNotFound());
        delete(newTenant(), url.formatted(employeeId)).andExpect(status().isNotFound());
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private ResultActions uploadPhoto(UUID tenantId, long employeeId, byte[] bytes) throws Exception {
        return mockMvc.perform(multipart(URL + "/" + employeeId + "/profile-image")
                .file(new MockMultipartFile("file", "photo.png", "image/png", bytes))
                .header(TestTenantConfig.TENANT_HEADER, tenantId.toString()));
    }

    @Test
    @DisplayName("입력 오류: 잘못된 성별·이메일 → 400 / 등록 값(채용 확정이 씀)의 사번 중복·없는 공통코드·다른 회사 부서 → 거절")
    void badRequests() throws Exception {
        long employeeId = createEmployee(tenant, "000101", "홍길동", devTeamId, null, null);
        put(tenant, URL + "/" + employeeId + "/personal", """
                {"gender": "X"}
                """).andExpect(status().isBadRequest());
        put(tenant, URL + "/" + employeeId + "/personal", """
                {"email": "not-email"}
                """).andExpect(status().isBadRequest());

        assertThrows(BusinessException.class, () -> createEmployee(tenant, "000101", "중복", devTeamId, null, null));
        assertThrows(BusinessException.class, () -> createEmployee(tenant, new EmployeeCreateRequest("000109", "코드오류",
                LocalDate.of(2024, 3, 4), devTeamId, null, null, null, "99", null, null, null)));
        UUID other = newTenant();
        long deptOfOther = createDepartment(other, "X100", "다른회사팀", null);
        assertThrows(BusinessException.class, () -> createEmployee(tenant, "000102", "침투", deptOfOther, null, null));
    }

    @Test
    @DisplayName("테넌트 격리: B 회사는 A 회사 직원을 조회·수정할 수 없다")
    void tenantIsolation() throws Exception {
        long employeeOfA = createEmployee(tenant, "000101", "홍길동", devTeamId, null, staffGradeId);
        UUID tenantB = newTenant();

        get(tenantB, URL).andExpect(jsonPath("$.totalElements").value(0));
        get(tenantB, URL + "?departmentId=" + devTeamId).andExpect(jsonPath("$.totalElements").value(0));
        get(tenantB, URL + "/" + employeeOfA).andExpect(status().isNotFound());
        get(tenantB, URL + "/" + employeeOfA + "/histories").andExpect(status().isNotFound());
        put(tenantB, URL + "/" + employeeOfA + "/personal", """
                {"mobile": "010-0000-0000"}
                """).andExpect(status().isNotFound());

        long deptOfB = createDepartment(tenantB, "D100", "B팀", null);
        createEmployee(tenantB, "000101", "김비", deptOfB, null, null); // 사번 중복은 테넌트별
        get(tenant, URL + "/" + employeeOfA).andExpect(jsonPath("$.name").value("홍길동"));
    }

    @Test
    @DisplayName("없는 직원 → 404")
    void notFound() throws Exception {
        get(tenant, URL + "/999999").andExpect(status().isNotFound());
        get(tenant, URL + "/999999/histories").andExpect(status().isNotFound());
        put(tenant, URL + "/999999/personal", """
                {"mobile": "010-0000-0000"}
                """).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("직원이 쓰고 있는 부서·직위·직급·직무는 사용 중지할 수 없다")
    void referencedOrganizationCannotBeDeactivated() throws Exception {
        createEmployee(tenant, new EmployeeCreateRequest("000101", "홍길동", LocalDate.of(2024, 3, 4),
                devTeamId, leaderId, staffGradeId, devJobId, null, null, null, null));

        post(tenant, "/hr/departments/batch", batch("", devTeamId)).andExpect(status().isBadRequest());
        post(tenant, "/hr/positions/batch", batch("", leaderId)).andExpect(status().isBadRequest());
        post(tenant, "/hr/grades/batch", batch("", staffGradeId)).andExpect(status().isBadRequest());
        post(tenant, "/hr/jobs/batch", batch("", devJobId)).andExpect(status().isBadRequest());
        // 사용 체크를 끄는 것도 같은 규칙
        post(tenant, "/hr/grades/batch", batch("""
                {"id": %d, "code": "G10", "name": "사원", "useYn": false}
                """.formatted(staffGradeId))).andExpect(status().isBadRequest());

        post(tenant, "/hr/departments/batch", batch("", planTeamId)).andExpect(status().isNoContent());
    }
}

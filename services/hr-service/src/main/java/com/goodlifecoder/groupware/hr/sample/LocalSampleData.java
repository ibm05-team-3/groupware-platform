package com.goodlifecoder.groupware.hr.sample;

import com.goodlifecoder.groupware.hr.appointment.AppointmentService;
import com.goodlifecoder.groupware.hr.appointment.dto.AppointmentItemRequest;
import com.goodlifecoder.groupware.hr.appointment.dto.AppointmentRequest;
import com.goodlifecoder.groupware.hr.appointment.dto.AppointmentResponse;
import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.dto.UseYnFilter;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.commoncode.CommonCodeGroups;
import com.goodlifecoder.groupware.hr.commoncode.CommonCodeService;
import com.goodlifecoder.groupware.hr.commoncode.dto.CommonCodeGroupRequest;
import com.goodlifecoder.groupware.hr.commoncode.dto.CommonCodeRequest;
import com.goodlifecoder.groupware.hr.department.DepartmentService;
import com.goodlifecoder.groupware.hr.department.dto.DepartmentRequest;
import com.goodlifecoder.groupware.hr.department.dto.DepartmentResponse;
import com.goodlifecoder.groupware.hr.employee.EmployeeService;
import com.goodlifecoder.groupware.hr.employee.HistoryContext;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeCreateRequest;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeePersonalRequest;
import com.goodlifecoder.groupware.hr.employee.record.EmployeeRecordService;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.CareerRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.EducationRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.FamilyRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.LanguageRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.LicenseRequest;
import com.goodlifecoder.groupware.hr.grade.GradeService;
import com.goodlifecoder.groupware.hr.grade.dto.GradeRequest;
import com.goodlifecoder.groupware.hr.grade.dto.GradeResponse;
import com.goodlifecoder.groupware.hr.job.JobService;
import com.goodlifecoder.groupware.hr.job.dto.JobRequest;
import com.goodlifecoder.groupware.hr.job.dto.JobResponse;
import com.goodlifecoder.groupware.hr.orgchart.OrgChartService;
import com.goodlifecoder.groupware.hr.orgchart.dto.OrgChartItemRequest;
import com.goodlifecoder.groupware.hr.orgchart.dto.OrgChartRequest;
import com.goodlifecoder.groupware.hr.orgchart.dto.OrgChartResponse;
import com.goodlifecoder.groupware.hr.position.PositionService;
import com.goodlifecoder.groupware.hr.position.dto.PositionRequest;
import com.goodlifecoder.groupware.hr.position.dto.PositionResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 로컬(H2) 실행용 샘플 데이터. local 프로필에서만 동작한다 (postgres 프로필에는 넣지 않음).
 *
 * local 은 H2 메모리 DB + ddl-auto=create 라 서버를 켤 때마다 빈 DB 로 시작하고, 그때마다 이 데이터가 들어간다.
 * 고정 테넌트(hr.tenant.fixed-id)에 기준정보·직원·인사기록·조직도·발령을 넣는다.
 *
 * 모든 값은 가상 데이터: 회사명 "굿라이프테크", 이름·사번·연락처(010-0000-xxxx)·주소·이메일(example.com) 모두 지어낸 값.
 * 현업 자료의 실제 회사명·부서명·실명·사번·연락처는 넣지 않는다.
 * 저장은 실제 서비스를 거치므로 검증 규칙도 그대로 적용된다.
 */
@Slf4j
@Component
@Profile("local")
@RequiredArgsConstructor
public class LocalSampleData implements ApplicationRunner {

    private final CommonCodeService commonCodeService;
    private final GradeService gradeService;
    private final PositionService positionService;
    private final JobService jobService;
    private final DepartmentService departmentService;
    private final EmployeeService employeeService;
    private final OrgChartService orgChartService;
    private final AppointmentService appointmentService;
    private final EmployeeRecordService recordService;

    @Value("${hr.tenant.fixed-id}")
    private String fixedTenantId;

    @Override
    public void run(ApplicationArguments args) {
        TenantContext.runAs(UUID.fromString(fixedTenantId), () -> {
            if (!departmentService.list(UseYnFilter.ALL, null, null, null).isEmpty()) {
                return; // 이미 있으면 다시 넣지 않음
            }
            seedCommonCodes();
            Map<String, Long> grades = seedGrades();
            Map<String, Long> positions = seedPositions();
            Map<String, Long> jobs = seedJobs();
            Map<String, Long> departments = seedDepartments();
            Map<String, Long> employees = seedEmployees(grades, positions, jobs, departments);
            seedRecords(employees);
            seedOrgChart(departments, employees);
            seedAppointments(grades, departments, positions, employees);
            log.info("로컬 샘플 데이터 생성 완료 (tenant={})", fixedTenantId);
        });
    }

    // ---------------------------------------------------------------------

    private void seedCommonCodes() {
        String[][] groups = {
                {CommonCodeGroups.APPOINTMENT_TYPE, "발령구분"}, {CommonCodeGroups.WORK_LOCATION, "근무지역"},
                {CommonCodeGroups.RESEARCH_ADMIN, "연구행정구분"},
                {CommonCodeGroups.EMPLOYMENT_TYPE, "직원구분"}, {CommonCodeGroups.JOB_FAMILY, "직종"},
                {CommonCodeGroups.RECRUIT_TYPE, "채용방법"},
                {CommonCodeGroups.WORKPLACE, "사업장"}, {CommonCodeGroups.EDUCATION_LEVEL, "최종학력"},
                {CommonCodeGroups.FAMILY_RELATION, "가족관계"}, {CommonCodeGroups.DEGREE, "학위구분"},
                {CommonCodeGroups.LANGUAGE, "외국어"}, {CommonCodeGroups.WORK_STATUS, "근무상태"}};
        List<CommonCodeGroupRequest> groupRows = new ArrayList<>();
        for (int i = 0; i < groups.length; i++) {
            groupRows.add(new CommonCodeGroupRequest(null, groups[i][0], groups[i][1], (i + 1) * 10, null, true));
        }
        commonCodeService.saveGroups(new BatchSaveRequest<>(groupRows, null));

        // 발령구분: 참조1 = 처리 방식 (AppointmentKind), 참조2 = 반드시 바뀌어야 하는 항목(DEPARTMENT·GRADE), 비고 = 확정 때 하는 일. 이 순서대로 화면에 나온다
        codes(CommonCodeGroups.APPOINTMENT_TYPE, new String[][]{
                {"A0", "채용", "HIRE", "확정 때 직원 등록"},
                {"30", "전보", "GENERAL", "부서·직위·직급 등 반영 (참조2: 부서가 바뀌어야 함)", "DEPARTMENT"},
                {"10", "승진", "GENERAL", "부서·직위·직급 등 반영 (참조2: 직급이 바뀌어야 함)", "GRADE"},
                {"80", "퇴직", "RESIGN"}, {"70", "휴직", "LEAVE"}, {"75", "복직", "RETURN"}});
        codes(CommonCodeGroups.WORK_LOCATION, new String[][]{{"01", "본사"}, {"02", "지사"}});
        codes(CommonCodeGroups.RESEARCH_ADMIN, new String[][]{{"01", "지원"}, {"02", "개발"}, {"03", "디자인"}});
        codes(CommonCodeGroups.EMPLOYMENT_TYPE, new String[][]{{"10", "임원"}, {"20", "정규직"}, {"30", "계약직"}});
        codes(CommonCodeGroups.JOB_FAMILY, new String[][]{{"10", "사무직"}, {"20", "연구직"}, {"30", "기술직"}});
        codes(CommonCodeGroups.RECRUIT_TYPE, new String[][]{{"10", "공채"}, {"20", "경채"}});
        codes(CommonCodeGroups.WORKPLACE, new String[][]{{"01", "본사"}, {"02", "연구소"}});
        codes(CommonCodeGroups.EDUCATION_LEVEL, new String[][]{
                {"10", "고졸"}, {"20", "전문대졸"}, {"30", "대졸"}, {"40", "석사"}, {"50", "박사"}});
        codes(CommonCodeGroups.FAMILY_RELATION, new String[][]{{"10", "배우자"}, {"20", "자녀"}, {"30", "부"}, {"40", "모"}});
        codes(CommonCodeGroups.DEGREE, new String[][]{
                {"10", "고졸"}, {"20", "전문학사"}, {"30", "학사"}, {"40", "석사"}, {"50", "박사"}});
        codes(CommonCodeGroups.LANGUAGE, new String[][]{{"EN", "영어"}, {"JA", "일본어"}, {"ZH", "중국어"}});
        codes(CommonCodeGroups.WORK_STATUS, new String[][]{
                {"ACTIVE", "근무"}, {"ON_LEAVE", "휴직"}, {"RESIGNED", "퇴직"}});
    }

    private void codes(String groupCode, String[][] values) {
        List<CommonCodeRequest> rows = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            String ref1 = values[i].length > 2 ? values[i][2] : null;
            String remark = values[i].length > 3 ? values[i][3] : null;
            String ref2 = values[i].length > 4 ? values[i][4] : null;
            rows.add(new CommonCodeRequest(null, values[i][0], values[i][1], null, null, null,
                    (i + 1) * 10, ref1, ref2, remark, true));
        }
        commonCodeService.saveCodes(groupCode, new BatchSaveRequest<>(rows, null));
    }

    private Map<String, Long> seedGrades() {
        Object[][] grades = { // 코드, 이름, 승진대상, 정렬, 사용
                {"00", "임원", false, 0, true}, {"01", "부장", false, 1, true}, {"02", "차장", true, 2, true},
                {"03", "과장", true, 3, true}, {"04", "대리", true, 4, true}, {"05", "주임", true, 5, true},
                {"06", "사원", true, 6, true}, {"51", "계약직", false, 51, true}};
        List<GradeRequest> rows = new ArrayList<>();
        for (Object[] g : grades) {
            rows.add(new GradeRequest(null, (String) g[0], (String) g[1], null, (Boolean) g[2],
                    (Integer) g[3], null, (Boolean) g[4]));
        }
        Map<String, Long> ids = new HashMap<>();
        gradeService.save(new BatchSaveRequest<>(rows, null));
        for (GradeResponse g : gradeService.list(UseYnFilter.ALL, null)) {
            ids.put(g.name(), g.id());
        }
        return ids;
    }

    private Map<String, Long> seedPositions() {
        Object[][] positions = {
                {"10", "대표이사", "President", true}, {"11", "부사장", null, true}, {"12", "전무", null, true},
                {"13", "이사", null, true}, {"15", "감사", "Auditor", true}, {"30", "본부장", "Director", true},
                {"35", "실장", null, true}, {"40", "팀장", null, true}};
        List<PositionRequest> rows = new ArrayList<>();
        for (Object[] p : positions) {
            rows.add(new PositionRequest(null, (String) p[0], (String) p[1], (String) p[2],
                    Integer.parseInt((String) p[0]), null, (Boolean) p[3]));
        }
        Map<String, Long> ids = new HashMap<>();
        positionService.save(new BatchSaveRequest<>(rows, null));
        for (PositionResponse p : positionService.list(UseYnFilter.ALL, null)) {
            ids.put(p.name(), p.id());
        }
        return ids;
    }

    private Map<String, Long> seedJobs() {
        String[][] jobs = {{"10", "업무"}, {"20", "개발"}, {"30", "영업"}, {"40", "디자인"}};
        List<JobRequest> rows = new ArrayList<>();
        for (String[] j : jobs) {
            rows.add(new JobRequest(null, j[0], j[1], null, Integer.parseInt(j[0]), null, true));
        }
        Map<String, Long> ids = new HashMap<>();
        jobService.save(new BatchSaveRequest<>(rows, null));
        for (JobResponse j : jobService.list(UseYnFilter.ALL, null)) {
            ids.put(j.name(), j.id());
        }
        return ids;
    }

    /** 상위 부서가 먼저 있어야 하므로 단계별로 저장 */
    private Map<String, Long> seedDepartments() {
        String[][][] levels = { // 코드, 이름, 상위코드, 근무지역, 연구행정
                {{"A0000", "굿라이프테크", null, "01", null}},
                {{"A1000", "대표이사실", "A0000", "01", null}, {"B1000", "경영지원실", "A0000", "01", "01"},
                        {"B2000", "기획실", "A0000", "01", "01"}, {"C1000", "개발본부", "A0000", "01", "02"},
                        {"D1000", "영업본부", "A0000", "02", null}, {"E1000", "기술연구소", "A0000", "01", "02"}},
                {{"B1100", "인사팀", "B1000", "01", "01"}, {"B1200", "재무팀", "B1000", "01", "01"},
                        {"B2100", "디자인팀", "B2000", "01", "03"}, {"C1100", "개발1팀", "C1000", "01", "02"},
                        {"C1200", "개발2팀", "C1000", "01", "02"}, {"C1300", "개발3팀", "C1000", "01", "02"},
                        {"D1100", "영업1팀", "D1000", "02", null}, {"D1200", "영업2팀", "D1000", "02", null}}};
        Set<String> fixed = Set.of("A0000", "A1000"); // 회사·대표이사실: 조직개편 때 건드리지 않는 부서
        Map<String, Long> ids = new HashMap<>();
        for (String[][] level : levels) {
            List<DepartmentRequest> rows = new ArrayList<>();
            for (String[] d : level) {
                rows.add(new DepartmentRequest(null, d[2] == null ? null : ids.get(d[2]), d[0], d[1], null,
                        "샘플-" + d[1], d[3], d[4], null, fixed.contains(d[0]) ? "조직개편 시 변경하지말기" : null, true));
            }
            departmentService.save(new BatchSaveRequest<>(rows, null));
            for (DepartmentResponse d : departmentService.list(UseYnFilter.ALL, null, null, null)) {
                ids.put(d.code(), d.id());
            }
        }
        return ids;
    }

    private Map<String, Long> seedEmployees(Map<String, Long> grades, Map<String, Long> positions,
                                            Map<String, Long> jobs, Map<String, Long> departments) {
        Object[][] employees = { // 사번, 이름, 부서코드, 직위, 직급, 직무, 직원구분, 입사일
                {"000101", "김민준", "A1000", "대표이사", "임원", "업무", "10", "2010-03-02"},
                {"000102", "이서연", "B1000", "실장", "부장", "업무", "20", "2012-01-02"},
                {"000103", "박도윤", "B1100", "팀장", "차장", "업무", "20", "2014-07-01"},
                {"000104", "최지우", "B1100", null, "대리", "업무", "20", "2020-03-02"},
                {"000105", "정하준", "B1200", "팀장", "과장", "업무", "20", "2016-09-01"},
                {"000106", "강서윤", "B2000", "실장", "부장", "업무", "20", "2013-03-04"},
                {"000107", "조시우", "B2100", "팀장", "과장", "디자인", "20", "2017-05-02"},
                {"000108", "윤지민", "C1000", "본부장", "임원", "개발", "10", "2011-02-01"},
                {"000109", "장예준", "C1100", "팀장", "차장", "개발", "20", "2015-03-02"},
                {"000110", "임수아", "C1100", null, "대리", "개발", "20", "2021-01-04"},
                {"000111", "한주원", "C1100", null, "사원", "개발", "20", "2024-01-02"},
                {"000112", "오하은", "C1200", "팀장", "과장", "개발", "20", "2016-03-02"},
                {"000113", "서건우", "C1200", null, "주임", "개발", "20", "2022-07-01"},
                {"000114", "신채원", "C1300", "팀장", "과장", "개발", "20", "2018-03-02"},
                {"000115", "권현우", "C1300", null, "사원", "개발", "30", "2025-02-03"},
                {"000116", "황지아", "D1000", "본부장", "부장", "영업", "20", "2012-09-03"},
                {"000117", "안선우", "D1100", "팀장", "차장", "영업", "20", "2015-11-02"},
                {"000118", "송다은", "D1200", "팀장", "과장", "영업", "20", "2017-02-01"},
                {"000119", "류준서", "E1000", "실장", "부장", "개발", "20", "2013-06-03"},
                {"000120", "전유나", "D1100", null, "사원", "영업", "20", "2023-03-02"},
                {"000121", "문태윤", "D1200", null, "대리", "영업", "20", "2019-04-01"}}; // 퇴직 발령 샘플 대상
        Map<String, Long> ids = new HashMap<>();
        int phone = 1001;
        for (Object[] e : employees) {
            String gradeName = (String) e[4];
            String jobFamily = "개발".equals(e[5]) ? "20" : "10";
            String workplace = "E1000".equals(e[2]) ? "02" : "01";
            // 직원 등록은 채용 발령 확정과 같은 경로 (샘플이라 발령 문서는 만들지 않음)
            Long id = employeeService.hire(new EmployeeCreateRequest((String) e[0], (String) e[1],
                    LocalDate.parse((String) e[7]), departments.get((String) e[2]),
                    e[3] == null ? null : positions.get((String) e[3]), grades.get(gradeName), jobs.get((String) e[5]),
                    (String) e[6], jobFamily, "10", workplace), HistoryContext.none()).getId();
            employeeService.updatePersonal(id, new EmployeePersonalRequest(null, null, String.valueOf(phone),
                    null, null, phone % 2 == 0 ? "F" : "M", LocalDate.of(1980 + phone % 20, 1 + phone % 12, 1 + phone % 27),
                    "SOLAR", "30", null, null, "010-0000-" + phone, null, "user" + phone + "@example.com",
                    "00000", "가상시 굿라이프구 샘플로 " + (phone - 1000), null, null, phone % 3 == 0, null));
            ids.put((String) e[0], id);
            phone++;
        }
        return ids;
    }

    /** 인사정보 하단 탭(가족·학력·경력·자격면허·어학) 샘플 */
    private void seedRecords(Map<String, Long> employees) {
        Long kim = employees.get("000104");
        recordService.saveFamilies(kim, new BatchSaveRequest<>(List.of(
                new FamilyRequest(null, "10", "가배우", LocalDate.of(1992, 4, 11), true, true, null),
                new FamilyRequest(null, "20", "가자녀", LocalDate.of(2021, 8, 3), true, true, null)), null));
        recordService.saveEducations(kim, new BatchSaveRequest<>(List.of(
                new EducationRequest(null, "가상대학교", "30", "경영학", LocalDate.of(2011, 3, 2),
                        LocalDate.of(2015, 2, 20), "졸업", null)), null));
        recordService.saveCareers(kim, new BatchSaveRequest<>(List.of(
                new CareerRequest(null, "가상상사", "총무팀", "사원", "총무", LocalDate.of(2015, 3, 2),
                        LocalDate.of(2020, 2, 28), null)), null));
        recordService.saveLicenses(kim, new BatchSaveRequest<>(List.of(
                new LicenseRequest(null, "가상자격 1급", null, "SAMPLE-0001", "가상협회", LocalDate.of(2016, 6, 1), null)),
                null));
        recordService.saveLanguages(kim, new BatchSaveRequest<>(List.of(
                new LanguageRequest(null, "EN", "TOEIC", "850", null, LocalDate.of(2025, 5, 10),
                        LocalDate.of(2027, 5, 10), null)), null));

        Long lim = employees.get("000110");
        recordService.saveFamilies(lim, new BatchSaveRequest<>(List.of(
                new FamilyRequest(null, "30", "나부친", LocalDate.of(1960, 1, 15), false, false, null)), null));
        recordService.saveEducations(lim, new BatchSaveRequest<>(List.of(
                new EducationRequest(null, "가상공과대학교", "40", "컴퓨터공학", LocalDate.of(2014, 3, 2),
                        LocalDate.of(2020, 8, 20), "졸업", null)), null));

        // 퇴직 샘플 대상: 퇴사하면 가족사항이 파기되는 것을 확인할 수 있게 미리 넣어 둔다
        recordService.saveFamilies(employees.get("000121"), new BatchSaveRequest<>(List.of(
                new FamilyRequest(null, "10", "다배우", LocalDate.of(1990, 9, 9), true, false, null)), null));
    }

    /** 조직도를 만들고(최상위만 생김) 현재 부서 구조 전체로 트리를 채워 형제 순서·부서장을 정한 뒤 확정 */
    private void seedOrgChart(Map<String, Long> departments, Map<String, Long> employees) {
        OrgChartResponse chart = orgChartService.save(new BatchSaveRequest<>(
                List.of(new OrgChartRequest(null, LocalDate.of(2026, 1, 1), "2026-01-01 조직도")), null)).getFirst();
        Map<String, String> heads = Map.ofEntries(
                Map.entry("A1000", "000101"), Map.entry("B1000", "000102"), Map.entry("B1100", "000103"),
                Map.entry("B1200", "000105"), Map.entry("B2000", "000106"), Map.entry("B2100", "000107"),
                Map.entry("C1000", "000108"), Map.entry("C1100", "000109"), Map.entry("C1200", "000112"),
                Map.entry("C1300", "000114"), Map.entry("D1000", "000116"), Map.entry("D1100", "000117"),
                Map.entry("D1200", "000118"), Map.entry("E1000", "000119"));
        List<OrgChartItemRequest> rows = new ArrayList<>();
        int order = 0;
        for (DepartmentResponse d : departmentService.list(UseYnFilter.Y, null, null, null)) {
            String head = heads.get(d.code());
            rows.add(new OrgChartItemRequest(d.id(), d.parentDepartmentId(), order++,
                    head == null ? null : employees.get(head)));
        }
        orgChartService.saveItems(chart.id(), rows);
        orgChartService.confirm(chart.id());
    }

    /** 확정된 퇴직 1건(퇴직자 조회·개인정보 정리 확인용) + 확정된 전보 1건 + 작성중 승진 1건 + 작성중 채용 1건 */
    private void seedAppointments(Map<String, Long> grades, Map<String, Long> departments,
                                  Map<String, Long> positions, Map<String, Long> employees) {
        AppointmentResponse resign = appointmentService.save(new BatchSaveRequest<>(List.of(
                new AppointmentRequest(null, LocalDate.of(2026, 3, 31), "80", "의원퇴직")),
                null)).getFirst();
        appointmentService.saveItems(resign.id(), new BatchSaveRequest<>(List.of(
                item(employees.get("000121"), null, null, null, "퇴직(의원퇴직) 발령을 명함")), null));
        appointmentService.confirm(resign.id());

        AppointmentResponse transfer = appointmentService.save(new BatchSaveRequest<>(List.of(
                new AppointmentRequest(null, LocalDate.of(2026, 7, 1), "30", "하반기 정기 전보")),
                null)).getFirst();
        appointmentService.saveItems(transfer.id(), new BatchSaveRequest<>(List.of(
                item(employees.get("000113"), departments.get("C1300"), null, null, "개발3팀으로 전보")), null));
        appointmentService.confirm(transfer.id());

        AppointmentResponse promotion = appointmentService.save(new BatchSaveRequest<>(List.of(
                new AppointmentRequest(null, LocalDate.of(2027, 1, 1), "10", "2027년 정기 승진")),
                null)).getFirst();
        appointmentService.saveItems(promotion.id(), new BatchSaveRequest<>(List.of(
                item(employees.get("000104"), departments.get("B1100"), null, grades.get("과장"), "대리 → 과장 승진"),
                item(employees.get("000110"), departments.get("C1100"), null, grades.get("과장"), "대리 → 과장 승진")),
                null));

        // 작성중 채용 1건: 확정하면 인사정보에 직원이 생긴다 (사번은 기존 최대값 다음)
        AppointmentResponse hire = appointmentService.save(new BatchSaveRequest<>(List.of(
                new AppointmentRequest(null, LocalDate.of(2027, 1, 2), "A0", "2027년 상반기 신입 채용")),
                null)).getFirst();
        appointmentService.saveItems(hire.id(), new BatchSaveRequest<>(List.of(
                new AppointmentItemRequest(null, null, appointmentService.nextEmpNo(), "나신입", "10", LocalDate.of(2027, 1, 2),
                        departments.get("C1100"), null, grades.get("사원"), null, "20", "20", "01",
                        null, null, null, null, null, "개발1팀 신입 채용")), null));

        // 휴직·복직·퇴직 확인용: 확정 휴직 1건(권현우 휴직 중) + 작성중 복직·휴직·퇴직 각 1건 (발령 화면 기본 조회기간 안의 날짜)
        AppointmentResponse leave = appointmentService.save(new BatchSaveRequest<>(List.of(
                new AppointmentRequest(null, LocalDate.of(2026, 9, 1), "70", "육아휴직")), null)).getFirst();
        appointmentService.saveItems(leave.id(), new BatchSaveRequest<>(List.of(
                statusItem(employees.get("000115"), LocalDate.of(2027, 2, 28), "육아휴직 (복직 예정 2027-02-28)")), null));
        appointmentService.confirm(leave.id());

        AppointmentResponse back = appointmentService.save(new BatchSaveRequest<>(List.of(
                new AppointmentRequest(null, LocalDate.of(2027, 2, 1), "75", "육아휴직 복직")), null)).getFirst();
        appointmentService.saveItems(back.id(), new BatchSaveRequest<>(List.of(
                statusItem(employees.get("000115"), null, "육아휴직 종료, 개발3팀 복귀")), null));

        AppointmentResponse leaveDraft = appointmentService.save(new BatchSaveRequest<>(List.of(
                new AppointmentRequest(null, LocalDate.of(2026, 12, 15), "70", "질병휴직")), null)).getFirst();
        appointmentService.saveItems(leaveDraft.id(), new BatchSaveRequest<>(List.of(
                statusItem(employees.get("000111"), LocalDate.of(2027, 6, 14), "질병휴직 (복직 예정 2027-06-14)")), null));

        AppointmentResponse resignDraft = appointmentService.save(new BatchSaveRequest<>(List.of(
                new AppointmentRequest(null, LocalDate.of(2026, 12, 31), "80", "의원퇴직")), null)).getFirst();
        appointmentService.saveItems(resignDraft.id(), new BatchSaveRequest<>(List.of(
                statusItem(employees.get("000120"), null, "개인 사유로 의원퇴직")), null));
    }

    /** 휴직·복직·퇴직 대상자: 주발령정보 없이 종료예정일자·발령사항만 */
    private static AppointmentItemRequest statusItem(Long employeeId, LocalDate expectedEndDate, String remark) {
        return new AppointmentItemRequest(null, employeeId, null, null, null, null, null, null, null, null,
                null, null, null, null, expectedEndDate, null, null, null, remark);
    }

    private static AppointmentItemRequest item(Long employeeId, Long departmentId, Long positionId, Long gradeId,
                                               String remark) {
        return new AppointmentItemRequest(null, employeeId, null, null, null, null, departmentId, positionId, gradeId, null,
                null, null, null, null, null, null, null, null, remark);
    }
}

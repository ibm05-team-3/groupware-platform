package com.goodlifecoder.groupware.hr.employee.record;

import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EmployeeRecordApiTest extends ApiTestSupport {

    @Autowired
    private EmployeeFamilyRepository familyRepository;

    private UUID tenant;
    private long employeeId;

    @BeforeEach
    void setUp() throws Exception {
        tenant = newTenant();
        long deptId = createDepartment(tenant, "D100", "개발팀", null);
        employeeId = createEmployee(tenant, "000101", "홍길동", deptId, null, null);
        createCodeGroup(tenant, "FAMILY_RELATION", "가족관계");
        createCodes(tenant, "FAMILY_RELATION", new String[]{"10", "배우자"}, new String[]{"20", "자녀"});
        createCodeGroup(tenant, "DEGREE", "학위");
        createCodes(tenant, "DEGREE", new String[]{"30", "학사"});
        createCodeGroup(tenant, "LANGUAGE", "외국어");
        createCodes(tenant, "LANGUAGE", new String[]{"EN", "영어"});
    }

    private String url(String tab) {
        return "/hr/employees/" + employeeId + "/" + tab;
    }

    private String saveUrl(String tab) {
        return "/hr/employees/" + employeeId + "/" + tab + "/batch";
    }

    @Test
    @DisplayName("가족사항: 추가 → 수정 → 행삭제(물리삭제)")
    void families() throws Exception {
        post(tenant, saveUrl("families"), batch("""
                {"relationCode": "10", "name": "김배우", "birthDate": "1991-02-03", "livingTogetherYn": true},
                {"relationCode": "20", "name": "홍자녀", "dependentYn": true}
                """)).andExpect(status().isNoContent());
        get(tenant, url("families")).andExpect(jsonPath("$.length()").value(2));

        long spouseId = idOf(get(tenant, url("families")), "name", "김배우");
        long childId = idOf(get(tenant, url("families")), "name", "홍자녀");
        post(tenant, saveUrl("families"), batch("""
                {"id": %d, "relationCode": "10", "name": "김배우", "livingTogetherYn": false, "remark": "별거"}
                """.formatted(spouseId), childId)).andExpect(status().isNoContent());
        get(tenant, url("families"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].livingTogetherYn").value(false))
                .andExpect(jsonPath("$[0].remark").value("별거"));

        // 지운 행은 DB 에서 없어진다
        assertThat(familyRepository.findById(childId)).isEmpty();
        // 이미 지운 행을 다시 지우거나 고치려 하면 404
        post(tenant, saveUrl("families"), batch("", childId)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("학력·경력·자격면허·어학 저장과 조회")
    void otherTabs() throws Exception {
        post(tenant, saveUrl("educations"), batch("""
                {"schoolName": "샘플대학교", "degreeCode": "30", "major": "컴퓨터공학",
                 "admissionDate": "2009-03-02", "graduationDate": "2013-02-20", "graduationStatus": "졸업"}
                """)).andExpect(status().isNoContent());
        get(tenant, url("educations")).andExpect(jsonPath("$[0].major").value("컴퓨터공학"));
        post(tenant, saveUrl("careers"), batch("""
                {"companyName": "이전회사", "positionName": "주임", "startDate": "2013-03-01", "endDate": "2018-02-28"}
                """)).andExpect(status().isNoContent());
        get(tenant, url("careers")).andExpect(jsonPath("$[0].companyName").value("이전회사"));
        post(tenant, saveUrl("licenses"), batch("""
                {"licenseName": "정보처리기사", "issuer": "한국산업인력공단", "acquiredDate": "2012-08-15"}
                """)).andExpect(status().isNoContent());
        get(tenant, url("licenses")).andExpect(jsonPath("$[0].licenseName").value("정보처리기사"));
        post(tenant, saveUrl("languages"), batch("""
                {"languageCode": "EN", "testName": "TOEIC", "score": "900", "testDate": "2024-05-01", "expiryDate": "2026-05-01"}
                """)).andExpect(status().isNoContent());
        get(tenant, url("languages")).andExpect(jsonPath("$[0].score").value("900"));

        get(tenant, url("educations")).andExpect(jsonPath("$.length()").value(1));
        get(tenant, url("careers")).andExpect(jsonPath("$.length()").value(1));
        get(tenant, url("licenses")).andExpect(jsonPath("$.length()").value(1));
        get(tenant, url("languages")).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    @DisplayName("입력 오류 → 400: 필수값 누락, 없는 코드, 기간 역전")
    void badRequests() throws Exception {
        post(tenant, saveUrl("families"), batch("""
                {"relationCode": "10", "name": ""}
                """)).andExpect(status().isBadRequest());
        post(tenant, saveUrl("families"), batch("""
                {"relationCode": "99", "name": "누구"}
                """)).andExpect(status().isBadRequest());
        post(tenant, saveUrl("educations"), batch("""
                {"schoolName": "샘플대학교", "admissionDate": "2013-03-02", "graduationDate": "2009-02-20"}
                """)).andExpect(status().isBadRequest());
        post(tenant, saveUrl("careers"), batch("""
                {"companyName": ""}
                """)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("테넌트 격리: B 회사는 A 회사 직원의 기록을 보거나 고칠 수 없다")
    void tenantIsolation() throws Exception {
        post(tenant, saveUrl("licenses"), batch("""
                {"licenseName": "정보처리기사"}
                """)).andExpect(status().isNoContent());
        long licenseId = idOf(get(tenant, url("licenses")), "licenseName", "정보처리기사");

        UUID tenantB = newTenant();
        get(tenantB, url("licenses")).andExpect(status().isNotFound());
        post(tenantB, saveUrl("licenses"), batch("""
                {"licenseName": "변조"}
                """)).andExpect(status().isNotFound());

        // B 의 직원 경로로 A 의 행 ID 를 지우려 해도 404
        long deptOfB = createDepartment(tenantB, "D100", "B팀", null);
        long employeeOfB = createEmployee(tenantB, "000101", "김비", deptOfB, null, null);
        post(tenantB, "/hr/employees/" + employeeOfB + "/licenses/batch", batch("", licenseId))
                .andExpect(status().isNotFound());

        get(tenant, url("licenses")).andExpect(jsonPath("$.length()").value(1));
    }
}

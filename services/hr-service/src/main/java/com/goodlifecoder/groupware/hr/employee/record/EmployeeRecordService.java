package com.goodlifecoder.groupware.hr.employee.record;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.exception.NotFoundException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.commoncode.CommonCodeGroups;
import com.goodlifecoder.groupware.hr.commoncode.CommonCodeService;
import com.goodlifecoder.groupware.hr.employee.Employee;
import com.goodlifecoder.groupware.hr.employee.EmployeeService;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.CareerRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.EducationRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.FamilyRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.LanguageRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.LicenseRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.Row;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordResponses.CareerResponse;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordResponses.EducationResponse;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordResponses.FamilyResponse;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordResponses.LanguageResponse;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordResponses.LicenseResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * 인사정보 하단 탭(가족·학력·경력·자격면허·어학) 조회·일괄저장.
 *
 * 다섯 탭 모두 저장 흐름이 같아서 saveRows() 하나로 처리한다:
 *   행삭제 → 수정 → 추가, 모든 행은 tenantId + employeeId 로 찾는다 (다른 직원·다른 회사 행은 404).
 *
 * 행삭제는 물리삭제 (2026-11-24 사용자 결정: 삭제 로직 전체 물리삭제).
 * 퇴사 시 가족사항 파기도 물리 삭제 (EmployeePersonnelService.resign, 제3자 개인정보라 보관 사유 없음).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EmployeeRecordService {

    private final EmployeeService employeeService;
    private final CommonCodeService commonCodeService;
    private final EmployeeFamilyRepository familyRepository;
    private final EmployeeEducationRepository educationRepository;
    private final EmployeeCareerRepository careerRepository;
    private final EmployeeLicenseRepository licenseRepository;
    private final EmployeeLanguageRepository languageRepository;

    /** 기록이 있는 탭 이름 (채용 확정취소 때 직원을 지워도 되는지 확인) */
    public List<String> tabsWithRecords(Long employeeId) {
        UUID tenantId = TenantContext.getTenantId();
        Map<String, EmployeeRecordRepository<?>> repositories = new LinkedHashMap<>();
        repositories.put("가족사항", familyRepository);
        repositories.put("학력사항", educationRepository);
        repositories.put("경력사항", careerRepository);
        repositories.put("자격면허", licenseRepository);
        repositories.put("어학성적", languageRepository);
        List<String> tabs = new ArrayList<>();
        repositories.forEach((tab, repository) -> {
            if (repository.existsByTenantIdAndEmployeeId(tenantId, employeeId)) {
                tabs.add(tab);
            }
        });
        return tabs;
    }

    // ---------- 가족사항 ----------
    public List<FamilyResponse> families(Long employeeId) {
        return list(employeeId, familyRepository, FamilyResponse::from);
    }

    @Transactional
    public void saveFamilies(Long employeeId, BatchSaveRequest<FamilyRequest> request) {
        request.rowsOrEmpty().forEach(r ->
                commonCodeService.validate(CommonCodeGroups.FAMILY_RELATION, r.relationCode(), "가족관계"));
        saveRows(employeeId, request, familyRepository, EmployeeFamily::create,
                (f, r) -> f.update(r.relationCode(), r.name(), r.birthDate(), Boolean.TRUE.equals(r.livingTogetherYn()),
                        Boolean.TRUE.equals(r.dependentYn()), r.remark()));
    }

    // ---------- 학력사항 ----------
    public List<EducationResponse> educations(Long employeeId) {
        return list(employeeId, educationRepository, EducationResponse::from);
    }

    @Transactional
    public void saveEducations(Long employeeId, BatchSaveRequest<EducationRequest> request) {
        request.rowsOrEmpty().forEach(r -> {
            commonCodeService.validate(CommonCodeGroups.DEGREE, r.degreeCode(), "학위");
            checkPeriod(r.admissionDate(), r.graduationDate(), "졸업일은 입학일 이후여야 합니다.");
        });
        saveRows(employeeId, request, educationRepository, EmployeeEducation::create,
                (e, r) -> e.update(r.schoolName(), r.degreeCode(), r.major(), r.admissionDate(),
                        r.graduationDate(), r.graduationStatus(), r.remark()));
    }

    // ---------- 경력사항 ----------
    public List<CareerResponse> careers(Long employeeId) {
        return list(employeeId, careerRepository, CareerResponse::from);
    }

    @Transactional
    public void saveCareers(Long employeeId, BatchSaveRequest<CareerRequest> request) {
        request.rowsOrEmpty().forEach(r -> checkPeriod(r.startDate(), r.endDate(), "퇴사일은 입사일 이후여야 합니다."));
        saveRows(employeeId, request, careerRepository, EmployeeCareer::create,
                (c, r) -> c.update(r.companyName(), r.departmentName(), r.positionName(), r.duty(),
                        r.startDate(), r.endDate(), r.remark()));
    }

    // ---------- 자격면허 ----------
    public List<LicenseResponse> licenses(Long employeeId) {
        return list(employeeId, licenseRepository, LicenseResponse::from);
    }

    @Transactional
    public void saveLicenses(Long employeeId, BatchSaveRequest<LicenseRequest> request) {
        saveRows(employeeId, request, licenseRepository, EmployeeLicense::create,
                (l, r) -> l.update(r.licenseName(), r.licenseGrade(), r.licenseNo(), r.issuer(),
                        r.acquiredDate(), r.remark()));
    }

    // ---------- 어학성적 ----------
    public List<LanguageResponse> languages(Long employeeId) {
        return list(employeeId, languageRepository, LanguageResponse::from);
    }

    @Transactional
    public void saveLanguages(Long employeeId, BatchSaveRequest<LanguageRequest> request) {
        request.rowsOrEmpty().forEach(r -> {
            commonCodeService.validate(CommonCodeGroups.LANGUAGE, r.languageCode(), "외국어");
            checkPeriod(r.testDate(), r.expiryDate(), "만료일은 응시일 이후여야 합니다.");
        });
        saveRows(employeeId, request, languageRepository, EmployeeLanguage::create,
                (l, r) -> l.update(r.languageCode(), r.testName(), r.score(), r.testGrade(),
                        r.testDate(), r.expiryDate(), r.remark()));
    }

    // ---------- 공통 ----------

    private <E extends EmployeeRecord, R> List<R> list(Long employeeId, EmployeeRecordRepository<E> repository,
                                                        Function<E, R> mapper) {
        Employee employee = employeeService.findEmployee(employeeId); // 다른 테넌트 직원이면 404
        return repository.findAllByTenantIdAndEmployeeIdAndUseYnTrueOrderByIdAsc(TenantContext.getTenantId(), employee.getId())
                .stream().map(mapper).toList();
    }

    private <E extends EmployeeRecord, Q extends Row> void saveRows(
            Long employeeId, BatchSaveRequest<Q> request, EmployeeRecordRepository<E> repository,
            BiFunction<UUID, Long, E> creator, BiConsumer<E, Q> updater) {
        UUID tenantId = TenantContext.getTenantId();
        Employee employee = employeeService.findEmployee(employeeId);
        if (employee.isResigned()) {
            throw new BusinessException("퇴사한 직원은 수정할 수 없습니다.");
        }
        for (Long id : request.deletedIdsOrEmpty()) {
            repository.delete(find(repository, id, tenantId, employee.getId()));
        }
        for (Q row : request.rowsOrEmpty()) {
            if (row.id() == null) {
                // IDENTITY 는 save() 순간 INSERT 되므로 값을 먼저 채운 뒤 저장 (NOT NULL 컬럼)
                E created = creator.apply(tenantId, employee.getId());
                updater.accept(created, row);
                repository.save(created);
            } else {
                updater.accept(find(repository, row.id(), tenantId, employee.getId()), row);
            }
        }
    }

    private static <E extends EmployeeRecord> E find(EmployeeRecordRepository<E> repository, Long id,
                                                      UUID tenantId, Long employeeId) {
        return repository.findByIdAndTenantIdAndEmployeeIdAndUseYnTrue(id, tenantId, employeeId)
                .orElseThrow(() -> new NotFoundException("행을 찾을 수 없습니다. id=" + id));
    }

    private static void checkPeriod(java.time.LocalDate from, java.time.LocalDate to, String message) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new BusinessException(message);
        }
    }
}

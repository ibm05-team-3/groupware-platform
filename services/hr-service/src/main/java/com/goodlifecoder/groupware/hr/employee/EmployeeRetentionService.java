package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.employee.record.EmployeeCareerRepository;
import com.goodlifecoder.groupware.hr.employee.record.EmployeeEducationRepository;
import com.goodlifecoder.groupware.hr.employee.record.EmployeeFamilyRepository;
import com.goodlifecoder.groupware.hr.employee.record.EmployeeLanguageRepository;
import com.goodlifecoder.groupware.hr.employee.record.EmployeeLicenseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 퇴사 보관 기간(기본 5년)이 지난 직원 정리. EmployeeRetentionJob 이 회사별로 부른다.
 * 직원 행: id·회사·퇴직 상태만 남기고 비움 (Employee.purgeAfterRetention)
 * 인적 기록(가족·학력·경력·자격면허·어학): 삭제
 * 회사 문서인 발령 내역·인사 이력·소속 이력은 남긴다 (2026-12-02 사용자 결정 — 예전 발령 문서가 깨지지 않게)
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EmployeeRetentionService {

    private final EmployeeRepository employeeRepository;
    private final EmployeeFamilyRepository familyRepository;
    private final EmployeeEducationRepository educationRepository;
    private final EmployeeCareerRepository careerRepository;
    private final EmployeeLicenseRepository licenseRepository;
    private final EmployeeLanguageRepository languageRepository;

    /** cutoff 이하(그날 포함)에 퇴사한 직원이 있는 회사 */
    public List<UUID> tenantsToPurge(LocalDate cutoff) {
        return employeeRepository.findTenantIdsByStatusAndResignDateOnOrBefore(EmployeeStatus.RESIGNED, cutoff);
    }

    /** 지금 회사(TenantContext)에서 cutoff 이하에 퇴사한 직원을 정리하고 그 수를 돌려준다 */
    @Transactional
    public int purgeExpired(LocalDate cutoff) {
        UUID tenantId = TenantContext.getTenantId();
        List<Employee> targets = employeeRepository
                .findAllByTenantIdAndStatusAndResignDateLessThanEqual(tenantId, EmployeeStatus.RESIGNED, cutoff);
        for (Employee employee : targets) {
            familyRepository.deleteAllByTenantIdAndEmployeeId(tenantId, employee.getId());
            educationRepository.deleteAllByTenantIdAndEmployeeId(tenantId, employee.getId());
            careerRepository.deleteAllByTenantIdAndEmployeeId(tenantId, employee.getId());
            licenseRepository.deleteAllByTenantIdAndEmployeeId(tenantId, employee.getId());
            languageRepository.deleteAllByTenantIdAndEmployeeId(tenantId, employee.getId());
            employee.purgeAfterRetention();
        }
        return targets.size();
    }
}

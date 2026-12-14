package com.goodlifecoder.groupware.hr.job;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.dto.UseYnFilter;
import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.exception.NotFoundException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.common.util.Keyword;
import com.goodlifecoder.groupware.hr.employee.EmployeeRepository;
import com.goodlifecoder.groupware.hr.employee.EmployeeStatus;
import com.goodlifecoder.groupware.hr.job.dto.JobRequest;
import com.goodlifecoder.groupware.hr.job.dto.JobResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** 직무코드 화면. 조회 + 그리드 일괄저장 (행삭제 → 수정 → 추가 순서) */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JobService {

    private final JobRepository jobRepository;
    private final EmployeeRepository employeeRepository;

    public List<JobResponse> list(UseYnFilter useYn, String keyword) {
        UUID tenantId = TenantContext.getTenantId();
        return jobRepository.findAllByTenantIdOrderBySortOrderAscCodeAsc(tenantId).stream()
                .filter(job -> useYn.matches(job.isUseYn()))
                .filter(job -> Keyword.matches(keyword, job.getCode(), job.getName()))
                .map(JobResponse::from)
                .toList();
    }

    public JobResponse get(Long jobId) {
        UUID tenantId = TenantContext.getTenantId();
        return jobRepository.findByIdAndTenantId(jobId, tenantId)
                .map(JobResponse::from)
                .orElseThrow(() -> notFound(jobId));
    }

    @Transactional
    public void save(BatchSaveRequest<JobRequest> request) {
        UUID tenantId = TenantContext.getTenantId();
        for (Long id : request.deletedIdsOrEmpty()) {
            Job job = find(tenantId, id);
            checkNotInUse(tenantId, job);
            jobRepository.delete(job);
        }
        jobRepository.flush(); // DELETE 를 INSERT 보다 먼저 보내 지운 코드를 같은 요청에서 다시 쓸 수 있게
        for (JobRequest row : request.rowsOrEmpty()) {
            if (row.id() != null) {
                Job job = find(tenantId, row.id());
                if (jobRepository.existsByTenantIdAndCodeAndIdNot(tenantId, row.code(), job.getId())) {
                    throw duplicatedCode(row.code());
                }
                if (job.isUseYn() && !row.useYn()) {
                    checkNotInUse(tenantId, job);
                }
                job.update(row.code(), row.name(), row.nameEn(), row.sortOrderOrDefault(), row.remark(), row.useYn());
            }
        }
        for (JobRequest row : request.rowsOrEmpty()) {
            if (row.id() == null) {
                if (jobRepository.existsByTenantIdAndCode(tenantId, row.code())) {
                    throw duplicatedCode(row.code());
                }
                jobRepository.save(Job.create(tenantId, row.code(), row.name(), row.nameEn(),
                        row.sortOrderOrDefault(), row.remark(), row.useYn()));
            }
        }
    }

    /** 재직·휴직 중인 직원이 이 직무면 사용 중지할 수 없다 */
    private void checkNotInUse(UUID tenantId, Job job) {
        if (employeeRepository.existsByTenantIdAndJobIdAndStatusNot(tenantId, job.getId(), EmployeeStatus.RESIGNED)) {
            throw new BusinessException("이 직무의 직원이 있어 삭제·사용 중지할 수 없습니다: " + job.getName());
        }
    }

    private Job find(UUID tenantId, Long jobId) {
        return jobRepository.findByIdAndTenantId(jobId, tenantId).orElseThrow(() -> notFound(jobId));
    }

    private static NotFoundException notFound(Long jobId) {
        return new NotFoundException("직무를 찾을 수 없습니다. id=" + jobId);
    }

    private static BusinessException duplicatedCode(String code) {
        return new BusinessException("이미 사용 중인 직무코드입니다 (미사용 직무 포함): " + code);
    }
}

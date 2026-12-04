package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.department.Department;
import com.goodlifecoder.groupware.hr.department.DepartmentRepository;
import com.goodlifecoder.groupware.hr.grade.Grade;
import com.goodlifecoder.groupware.hr.grade.GradeRepository;
import com.goodlifecoder.groupware.hr.job.Job;
import com.goodlifecoder.groupware.hr.job.JobRepository;
import com.goodlifecoder.groupware.hr.position.Position;
import com.goodlifecoder.groupware.hr.position.PositionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 직원·발령·조직도가 함께 쓰는 기준정보(부서·직위·직급·직무) 조회 도우미.
 *
 * active*(): 요청에 들어온 ID 가 "우리 회사 것 + 사용 중" 인지 확인.
 *   요청 값이 잘못된 것이므로 404 가 아니라 400(BusinessException).
 *   다른 테넌트의 ID 도 같은 메시지 → 다른 회사에 그 ID 가 있는지 알려주지 않는다.
 */
@Component
@RequiredArgsConstructor
public class OrganizationReader {

    private final DepartmentRepository departmentRepository;
    private final PositionRepository positionRepository;
    private final GradeRepository gradeRepository;
    private final JobRepository jobRepository;

    public OrganizationNames loadNames() {
        UUID tenantId = TenantContext.getTenantId();
        return new OrganizationNames(
                nameMap(departmentRepository.findAllByTenantId(tenantId), Department::getId, Department::getName),
                nameMap(positionRepository.findAllByTenantId(tenantId), Position::getId, Position::getName),
                nameMap(gradeRepository.findAllByTenantId(tenantId), Grade::getId, Grade::getName),
                nameMap(jobRepository.findAllByTenantId(tenantId), Job::getId, Job::getName));
    }

    public Department activeDepartment(Long departmentId) {
        return departmentRepository.findByIdAndTenantIdAndUseYn(departmentId, TenantContext.getTenantId(), true)
                .orElseThrow(() -> new BusinessException("존재하지 않거나 사용 중지된 부서입니다. id=" + departmentId));
    }

    /** null 이면 null (직위 없는 팀원) */
    public Position activePositionOrNull(Long positionId) {
        if (positionId == null) {
            return null;
        }
        return positionRepository.findByIdAndTenantIdAndUseYn(positionId, TenantContext.getTenantId(), true)
                .orElseThrow(() -> new BusinessException("존재하지 않거나 사용 중지된 직위입니다. id=" + positionId));
    }

    public Grade activeGrade(Long gradeId) {
        return gradeRepository.findByIdAndTenantIdAndUseYn(gradeId, TenantContext.getTenantId(), true)
                .orElseThrow(() -> new BusinessException("존재하지 않거나 사용 중지된 직급입니다. id=" + gradeId));
    }

    public Job activeJob(Long jobId) {
        return jobRepository.findByIdAndTenantIdAndUseYn(jobId, TenantContext.getTenantId(), true)
                .orElseThrow(() -> new BusinessException("존재하지 않거나 사용 중지된 직무입니다. id=" + jobId));
    }

    /** 이력에 남길 소속 표시. 예) "개발팀 / 팀장", 직위가 없으면 "개발팀" */
    public static String label(Department department, Position position) {
        return position == null ? department.getName() : department.getName() + " / " + position.getName();
    }

    private static <T> Map<Long, String> nameMap(List<T> items, Function<T, Long> id, Function<T, String> name) {
        return items.stream().collect(Collectors.toMap(id, name));
    }
}

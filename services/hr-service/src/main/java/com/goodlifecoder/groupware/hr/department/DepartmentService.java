package com.goodlifecoder.groupware.hr.department;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.dto.UseYnFilter;
import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.exception.NotFoundException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.common.util.Keyword;
import com.goodlifecoder.groupware.hr.commoncode.CommonCodeGroups;
import com.goodlifecoder.groupware.hr.commoncode.CommonCodeService;
import com.goodlifecoder.groupware.hr.department.dto.DepartmentRequest;
import com.goodlifecoder.groupware.hr.department.dto.DepartmentResponse;
import com.goodlifecoder.groupware.hr.employee.EmployeeAssignmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 부서코드 화면. 조회 + 그리드 일괄저장 (수정 → 행삭제(하위부터) → 추가 순서).
 * 테넌트는 항상 TenantContext 에서 꺼낸다 (파라미터로 받지 않음 → 클라이언트가 바꿀 방법이 없다).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DepartmentService {

    private final DepartmentRepository departmentRepository;
    private final EmployeeAssignmentRepository employeeAssignmentRepository;
    private final CommonCodeService commonCodeService;

    public List<DepartmentResponse> list(UseYnFilter useYn, String keyword,
                                         String workLocationCode, String researchAdminCode) {
        UUID tenantId = TenantContext.getTenantId();
        return departmentRepository.findAllByTenantIdOrderByIdAsc(tenantId).stream()
                .filter(d -> useYn.matches(d.isUseYn()))
                .filter(d -> Keyword.matches(keyword, d.getCode(), d.getName()))
                .filter(d -> workLocationCode == null || workLocationCode.equals(d.getWorkLocationCode()))
                .filter(d -> researchAdminCode == null || researchAdminCode.equals(d.getResearchAdminCode()))
                .map(DepartmentResponse::from)
                .toList();
    }

    /** 사용 중지된 부서도 조회된다 (과거 이력·다른 서비스가 부서명을 확인해야 하므로) */
    public DepartmentResponse get(Long departmentId) {
        UUID tenantId = TenantContext.getTenantId();
        return departmentRepository.findByIdAndTenantId(departmentId, tenantId)
                .map(DepartmentResponse::from)
                .orElseThrow(() -> notFound(departmentId));
    }

    @Transactional
    public void save(BatchSaveRequest<DepartmentRequest> request) {
        UUID tenantId = TenantContext.getTenantId();
        Set<Long> deleting = new HashSet<>(request.deletedIdsOrEmpty());
        // 수정 → 삭제 → 추가 순서.
        // 수정을 먼저: 같은 저장에서 위임전결을 비우고 그 부서를 지우는 경우, 삭제 검사 때 이미 비워져 있게
        for (DepartmentRequest row : request.rowsOrEmpty()) {
            if (row.id() != null) {
                update(tenantId, row, deleting);
            }
        }
        departmentRepository.flush();
        // 삭제는 하위부터: 상위·하위를 함께 지울 때 상위를 먼저 지우면 하위가 아직 참조하고 있다 (깊이는 한 번씩만 계산)
        Map<Department, Integer> depths = new HashMap<>();
        deleting.forEach(id -> {
            Department department = find(tenantId, id);
            depths.put(department, depth(tenantId, department));
        });
        List<Department> toDelete = depths.keySet().stream()
                .sorted(Comparator.comparing(depths::get).reversed())
                .toList();
        // 함께 지우는 부서끼리의 위임전결은 먼저 끊는다 (순서와 상관없이 FK 에 걸리지 않게, 서로 가리켜도)
        toDelete.stream().filter(d -> deleting.contains(d.getDelegatedDepartmentId())).forEach(Department::clearDelegated);
        departmentRepository.flush();
        for (Department department : toDelete) {
            checkCanDeactivate(tenantId, department, deleting);
            checkCanDelete(tenantId, department, deleting);
            departmentRepository.delete(department);
            departmentRepository.flush(); // 하나씩 반영해 다음 상위 부서 검사가 지운 하위를 보지 않게
        }
        // 추가는 삭제 뒤: 지운 코드를 같은 요청에서 다시 쓸 수 있게
        for (DepartmentRequest row : request.rowsOrEmpty()) {
            if (row.id() == null) {
                create(tenantId, row);
            }
        }
    }

    private void create(UUID tenantId, DepartmentRequest row) {
        if (departmentRepository.existsByTenantIdAndCode(tenantId, row.code())) {
            throw duplicatedCode(row.code());
        }
        validateCodes(row);
        validateDelegated(tenantId, null, row.delegatedDepartmentId());
        if (row.parentDepartmentId() != null) {
            departmentRepository.findByIdAndTenantIdAndUseYn(row.parentDepartmentId(), tenantId, true)
                    .orElseThrow(() -> new BusinessException(
                            "상위 부서가 존재하지 않거나 사용 중지되었습니다. id=" + row.parentDepartmentId()));
        }
        Department department = departmentRepository.save(
                Department.create(tenantId, row.parentDepartmentId(), row.code(), row.name(), 0));
        applyInfo(department, row);
    }

    private void update(UUID tenantId, DepartmentRequest row, Set<Long> deleting) {
        Department department = find(tenantId, row.id());
        if (departmentRepository.existsByTenantIdAndCodeAndIdNot(tenantId, row.code(), department.getId())) {
            throw duplicatedCode(row.code());
        }
        validateCodes(row);
        validateDelegated(tenantId, department.getId(), row.delegatedDepartmentId());
        if (department.isUseYn() && !row.useYn()) {
            checkCanDeactivate(tenantId, department, deleting);
        }
        applyInfo(department, row);
    }

    private static void applyInfo(Department department, DepartmentRequest row) {
        department.updateInfo(row.code(), row.name(), row.nameEn(), row.abbrName(), row.workLocationCode(),
                row.researchAdminCode(), row.delegatedDepartmentId(),
                row.remark(), row.useYn());
    }

    /** 근무지역 등은 이 회사의 사용 중 공통코드여야 한다 */
    private void validateCodes(DepartmentRequest row) {
        commonCodeService.validate(CommonCodeGroups.WORK_LOCATION, row.workLocationCode(), "근무지역");
        commonCodeService.validate(CommonCodeGroups.RESEARCH_ADMIN, row.researchAdminCode(), "연구행정구분");
    }

    /** 위임전결 부서는 같은 회사의 다른 부서여야 한다 */
    private void validateDelegated(UUID tenantId, Long selfId, Long delegatedId) {
        if (delegatedId == null) {
            return;
        }
        if (Objects.equals(selfId, delegatedId)) {
            throw new BusinessException("위임전결 부서로 자기 자신을 지정할 수 없습니다.");
        }
        departmentRepository.findByIdAndTenantId(delegatedId, tenantId)
                .orElseThrow(() -> new BusinessException("위임전결 부서가 존재하지 않습니다. id=" + delegatedId));
    }

    /**
     * 물리삭제는 이 부서를 가리키는 행이 하나도 없을 때만 (2026-11-24 물리삭제 결정).
     * 사용 중지 검사(지금 쓰는 곳)에 더해, 지난 소속·발령·조직도·사용 중지된 하위 부서·위임전결까지 본다.
     * 남아 있으면 PostgreSQL 은 FK 오류, H2 는 고아 행이 생겨 조직도 조회가 깨진다 → 사용 중지로 안내
     */
    private void checkCanDelete(UUID tenantId, Department department, Set<Long> deleting) {
        Long id = department.getId();
        List<String> usedBy = new ArrayList<>();
        // 같은 저장에서 함께 지우는 부서는 빼고 본다 (하위는 먼저 지워지고, 위임전결은 위에서 이미 끊음)
        if (departmentRepository.findAllByTenantIdAndParentDepartmentId(tenantId, id).stream()
                .anyMatch(child -> !deleting.contains(child.getId()))) {
            usedBy.add("하위 부서");
        }
        if (departmentRepository.findAllByTenantIdAndDelegatedDepartmentId(tenantId, id).stream()
                .anyMatch(other -> !deleting.contains(other.getId()))) {
            usedBy.add("다른 부서의 위임전결");
        }
        if (employeeAssignmentRepository.existsByTenantIdAndDepartmentId(tenantId, id)) {
            usedBy.add("직원 소속 이력");
        }
        if (departmentRepository.usedByAppointment(tenantId, id)) {
            usedBy.add("발령");
        }
        if (departmentRepository.usedByOrgChart(tenantId, id)) {
            usedBy.add("조직도");
        }
        if (!usedBy.isEmpty()) {
            throw new BusinessException("%s에서 쓰고 있는 부서라 삭제할 수 없습니다. 사용여부를 해제(사용 중지)하세요: %s"
                    .formatted(String.join("·", usedBy), department.getName()));
        }
    }

    /** 삭제·사용 중지 조건: 하위 부서나 현재 소속 직원이 없어야 한다 (조직이 붕 뜨는 것을 방지). 같은 저장에서 지우는 하위는 제외 */
    private void checkCanDeactivate(UUID tenantId, Department department, Set<Long> deleting) {
        if (departmentRepository.findAllByTenantIdAndParentDepartmentId(tenantId, department.getId()).stream()
                .anyMatch(child -> child.isUseYn() && !deleting.contains(child.getId()))) {
            throw new BusinessException("하위 부서가 있는 부서는 삭제·사용 중지할 수 없습니다: " + department.getName());
        }
        if (employeeAssignmentRepository.existsByTenantIdAndDepartmentIdAndEndDateIsNull(tenantId, department.getId())) {
            throw new BusinessException("소속 직원이 있는 부서는 삭제·사용 중지할 수 없습니다: " + department.getName());
        }
    }

    /** 부서 테이블 기준 깊이 (최상위 0). 순환이 있어도 끝나게 부서 수만큼만 올라간다 */
    private int depth(UUID tenantId, Department department) {
        int depth = 0;
        Long parent = department.getParentDepartmentId();
        while (parent != null && depth < 1000) {
            depth++;
            parent = departmentRepository.findByIdAndTenantId(parent, tenantId).map(Department::getParentDepartmentId).orElse(null);
        }
        return depth;
    }

    private Department find(UUID tenantId, Long departmentId) {
        return departmentRepository.findByIdAndTenantId(departmentId, tenantId).orElseThrow(() -> notFound(departmentId));
    }

    private static NotFoundException notFound(Long departmentId) {
        return new NotFoundException("부서를 찾을 수 없습니다. id=" + departmentId);
    }

    private static BusinessException duplicatedCode(String code) {
        return new BusinessException("이미 사용 중인 부서코드입니다 (미사용 부서 포함): " + code);
    }
}

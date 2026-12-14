package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.dto.PageResponse;
import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.exception.ConflictException;
import com.goodlifecoder.groupware.hr.common.exception.NotFoundException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.commoncode.CommonCodeGroups;
import com.goodlifecoder.groupware.hr.commoncode.CommonCodeService;
import com.goodlifecoder.groupware.hr.department.Department;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeCreateRequest;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeDetailResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeDirectoryResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeHistoryResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeIdResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeNameResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeUserIdResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeePersonalRequest;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeSearchCondition;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeSummaryResponse;
import com.goodlifecoder.groupware.hr.position.Position;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 인사정보 화면: 직원 조회·신규 등록·기본사항/인적사항 저장.
 * 부서·직위·직급·근무상태 변경은 발령(AppointmentService → EmployeePersonnelService)으로만 한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EmployeeService {

    private final EmployeeRepository employeeRepository;
    private final EmployeeAssignmentRepository assignmentRepository;
    private final EmployeeHistoryRepository historyRepository;
    private final OrganizationReader organization;
    private final CommonCodeService commonCodeService;
    private final ProfileImageStorage profileImageStorage;

    // ===================== 조회 =====================

    /** 직원 목록·사번 팝업 (사번순) */
    public PageResponse<EmployeeSummaryResponse> list(EmployeeSearchCondition condition, int page, int size) {
        UUID tenantId = TenantContext.getTenantId();
        Page<Employee> employees = employeeRepository.findAll(
                searchCondition(tenantId, condition), PageRequest.of(page, size, Sort.by("empNo")));

        Map<Long, EmployeeAssignment> mainByEmployeeId = mainAssignments(employees.map(Employee::getId).getContent());
        OrganizationNames names = organization.loadNames();
        return PageResponse.from(employees.map(
                employee -> EmployeeSummaryResponse.of(employee, mainByEmployeeId.get(employee.getId()), names)));
    }

    /** 직원용 직원 찾기: 재직·휴직자를 관리자 목록과 같은 조건·순서로 찾고 업무 정보만 내보낸다 */
    public PageResponse<EmployeeDirectoryResponse> directory(Long departmentId, String keyword, int page, int size) {
        PageResponse<EmployeeSummaryResponse> employees =
                list(new EmployeeSearchCondition(null, false, null, departmentId, keyword), page, size);
        return new PageResponse<>(employees.content().stream().map(EmployeeDirectoryResponse::from).toList(),
                employees.page(), employees.size(), employees.totalElements(), employees.totalPages());
    }

    /** 내 직원 id: 토큰 sub 에 연결된 이 회사 직원. 없으면 404 → 호출한 서비스는 직원 기능을 막는다 */
    public EmployeeIdResponse findMyId(UUID userId) {
        return new EmployeeIdResponse(findLinkedEmployee(TenantContext.getTenantId(), userId).getId());
    }

    /** 내 이름: 로그인 계정에 연결된 직원의 이름. 연결된 직원이 없으면 404 */
    public EmployeeNameResponse findMyName(UUID userId) {
        return new EmployeeNameResponse(findLinkedEmployee(TenantContext.getTenantId(), userId).getName());
    }

    /** 내 인사정보 (직원 본인 조회 화면). 연결된 재직 직원이 없으면 404 */
    public EmployeeDetailResponse findMyDetail(UUID userId) {
        UUID tenantId = TenantContext.getTenantId();
        return toDetail(tenantId, findLinkedEmployee(tenantId, userId)).withoutRemark();
    }

    /** 내 사진. 연결된 직원이 없거나 사진이 없으면 404 */
    public ProfileImageStorage.StoredImage myProfileImage(UUID userId) {
        return loadProfileImage(findLinkedEmployee(TenantContext.getTenantId(), userId).getProfileImageKey());
    }

    public EmployeeDetailResponse get(Long employeeId) {
        UUID tenantId = TenantContext.getTenantId();
        return toDetail(tenantId, findEmployee(tenantId, employeeId));
    }

    /** 인사 이력 (취소된 발령의 이력 제외). '승진/승급' 탭은 화면에서 PROMOTION 만 거른다 */
    public List<EmployeeHistoryResponse> histories(Long employeeId) {
        UUID tenantId = TenantContext.getTenantId();
        findEmployee(tenantId, employeeId); // 다른 테넌트 직원이면 여기서 404
        return historyRepository
                .findAllByTenantIdAndEmployeeIdAndCancelledYnOrderByEffectiveDateDescIdDesc(tenantId, employeeId, false)
                .stream()
                .map(EmployeeHistoryResponse::from)
                .toList();
    }

    /** 다른 기능(발령·조직도)이 여러 직원의 주소속을 한 번에 필요로 할 때 */
    public Map<Long, EmployeeAssignment> mainAssignments(List<Long> employeeIds) {
        if (employeeIds.isEmpty()) {
            return Map.of();
        }
        return assignmentRepository.findAllByTenantIdAndEmployeeIdInAndAssignTypeAndEndDateIsNull(
                        TenantContext.getTenantId(), employeeIds, AssignType.MAIN).stream()
                .collect(Collectors.toMap(EmployeeAssignment::getEmployeeId, Function.identity(), (a, b) -> a));
    }

    // ===================== 등록·저장 =====================

    /**
     * 직원 등록 = 직원 1행 + 주소속(MAIN) 1행 + 입사(HIRE) 이력 1행. 직원 등록은 채용 발령 확정으로만 한다(2026-12-02 인사정보 [신규] 삭제).
     * 입사 이력에 발령을 남겨 확정취소 때 함께 지울 수 있게 한다
     */
    @Transactional
    public Employee hire(EmployeeCreateRequest request, HistoryContext context) {
        return register(request, context);
    }

    /**
     * 채용 확정취소: 그 직원을 통째로 지운다 (물리삭제). 직원 행을 참조하는 다른 데이터(다른 발령·가족 등)가
     * 없는지는 부르는 쪽(AppointmentService)이 먼저 확인한다. 사진 파일은 커밋 뒤 지운다.
     */
    @Transactional
    public void deleteHired(Long employeeId) {
        UUID tenantId = TenantContext.getTenantId();
        Employee employee = findEmployee(tenantId, employeeId);
        historyRepository.deleteAll(historyRepository.findAllByTenantIdAndEmployeeId(tenantId, employeeId));
        assignmentRepository.deleteAll(assignmentRepository.findAllByTenantIdAndEmployeeId(tenantId, employeeId));
        profileImageStorage.deleteAfterCommit(employee.getProfileImageKey());
        employeeRepository.delete(employee);
    }

    /** 사번 목록 (채용 발령의 다음 사번 계산용) */
    public List<String> empNos() {
        return employeeRepository.findEmpNosByTenantId(TenantContext.getTenantId());
    }

    private Employee register(EmployeeCreateRequest request, HistoryContext context) {
        UUID tenantId = TenantContext.getTenantId();
        String empNo = request.empNo().trim(); // 앞뒤 공백이 붙은 같은 사번이 따로 생기지 않게
        if (employeeRepository.existsByTenantIdAndEmpNo(tenantId, empNo)) {
            throw new BusinessException("이미 사용 중인 사번입니다: " + empNo);
        }
        // 참조하는 기준정보가 "우리 회사 것 + 사용 중" 인지 확인 (다른 테넌트 ID 를 넣어도 여기서 걸림)
        Department department = organization.activeDepartment(request.departmentId());
        Position position = organization.activePositionOrNull(request.positionId());
        if (request.gradeId() != null) {
            organization.activeGrade(request.gradeId());
        }
        if (request.jobId() != null) {
            organization.activeJob(request.jobId());
        }
        validateWorkCodes(request.employmentTypeCode(), request.jobFamilyCode(), request.recruitTypeCode(), request.workplaceCode());

        Employee employee = employeeRepository.save(Employee.create(
                tenantId, empNo, request.name(), request.hireDate(), request.gradeId(), request.jobId(),
                request.employmentTypeCode(), request.jobFamilyCode(), request.recruitTypeCode(), request.workplaceCode()));

        assignmentRepository.save(EmployeeAssignment.create(
                tenantId, employee.getId(), department.getId(), request.positionId(), AssignType.MAIN, request.hireDate()));

        historyRepository.save(EmployeeHistory.record(tenantId, employee.getId(), HistoryType.HIRE,
                null, null, department.getId(), OrganizationReader.label(department, position),
                request.hireDate(), context));
        return employee;
    }

    /** 인적사항 저장 */
    @Transactional
    public EmployeeDetailResponse updatePersonal(Long employeeId, EmployeePersonalRequest r) {
        UUID tenantId = TenantContext.getTenantId();
        Employee employee = findModifiable(tenantId, employeeId);
        commonCodeService.validate(CommonCodeGroups.EDUCATION_LEVEL, r.educationLevelCode(), "최종학력");
        employee.updatePersonal(r.nameEn(), r.nameHanja(), r.extensionNo(), r.duty(), r.remark(),
                EmployeePersonalInfo.of(r.gender(), r.birthDate(), r.calendarType(), r.educationLevelCode(),
                        r.schoolDept(), r.major(), r.mobile(), r.emergencyPhone(), r.email(), r.zipCode(),
                        r.address(), r.addressDetail(), r.addressEn(), r.marriedYn(), r.nationality()));
        return toDetail(tenantId, employee);
    }

    @Transactional
    public EmployeeDetailResponse changeProfileImage(Long employeeId, MultipartFile file) {
        UUID tenantId = TenantContext.getTenantId();
        Employee employee = findModifiable(tenantId, employeeId);
        String oldKey = employee.getProfileImageKey();
        employee.changeProfileImage(profileImageStorage.save(tenantId, file));
        profileImageStorage.deleteAfterCommit(oldKey); // 이전 사진 파일은 남기지 않는다
        return toDetail(tenantId, employee);
    }

    /** 사진 파일. 키는 그 회사 직원 행에서만 꺼내므로 다른 회사 사진은 볼 수 없다 */
    public ProfileImageStorage.StoredImage profileImage(Long employeeId) {
        return loadProfileImage(findEmployee(employeeId).getProfileImageKey());
    }

    private ProfileImageStorage.StoredImage loadProfileImage(String key) {
        ProfileImageStorage.StoredImage image = key == null ? null : profileImageStorage.load(key);
        if (image == null) {
            throw new NotFoundException("등록된 사진이 없습니다.");
        }
        return image;
    }

    /**
     * 초대 직원 등록: 초대 수락한 계정을 초대에 지정한 직원에 연결한다 (user-service 가 호출).
     * 비어 있을 때만 넣고 이미 있는 연결은 바꾸지 않는다. 같은 계정으로 다시 오면(재시도) 그대로 성공.
     */
    @Transactional
    public EmployeeUserIdResponse registerInvitedUser(Long employeeId, UUID userId) {
        return linkUser(employeeId, userId, false);
    }

    /** 관리자가 직원에 계정을 연결: 비어 있으면 넣고, 다른 계정이 있으면 바꾼다 */
    @Transactional
    public EmployeeUserIdResponse updateUserId(Long employeeId, UUID userId) {
        return linkUser(employeeId, userId, true);
    }

    /** 관리자가 직원의 계정 연결을 끊는다. 이미 비어 있어도 그대로 성공 */
    @Transactional
    public EmployeeUserIdResponse deleteUserId(Long employeeId) {
        Employee employee = lockEmployee(TenantContext.getTenantId(), employeeId);
        employee.linkUser(null);
        employeeRepository.flush(); // updated_at 을 채워 응답에 넣는다
        return EmployeeUserIdResponse.from(employee);
    }

    /**
     * 직원에 계정 연결. replace=false 면 다른 계정이 이미 있을 때 409, true 면 바꾼다.
     * 잠금: 퇴사 확정과 겹치면 끝난 뒤 퇴사 상태를 보고 거절 (안 잠그면 퇴사가 비운 user_id 를 다시 채울 수 있음)
     */
    private EmployeeUserIdResponse linkUser(Long employeeId, UUID userId, boolean replace) {
        UUID tenantId = TenantContext.getTenantId();
        // 잠그기 전에는 id 만 읽는다: 엔티티를 먼저 올려 두면 뒤의 FOR UPDATE 가 기다린 뒤에도 Hibernate 가 옛 값을 돌려준다
        Long holderId = employeeRepository.findIdByTenantIdAndUserId(tenantId, userId).orElse(null);
        // 이 계정을 가진 다른 직원 행도 비울 수 있어 함께 잠근다. 발령 확정(lockEmployees)과 같은 id 순서 → 교착 방지
        Map<Long, Employee> locked = new HashMap<>();
        Stream.of(employeeId, holderId).filter(Objects::nonNull).distinct().sorted()
                .forEach(id -> locked.put(id, lockEmployee(tenantId, id)));
        Employee employee = locked.get(employeeId);
        if (employee.isResigned()) { // 퇴사자에 연결이 남아 있어도 재시도 성공으로 보지 않는다
            throw new ConflictException("퇴사한 직원에는 계정을 연결할 수 없습니다.");
        }
        if (userId.equals(employee.getUserId())) {
            return EmployeeUserIdResponse.from(employee);
        }
        if (employee.getUserId() != null && !replace) {
            throw new ConflictException("이미 다른 계정이 연결된 직원입니다.");
        }
        Employee holder = holderId == null ? null : locked.get(holderId);
        if (holder != null && userId.equals(holder.getUserId())) { // 잠그기 전에 연결이 바뀌었을 수 있어 다시 확인
            if (!holder.isResigned()) {
                throw new ConflictException("이미 다른 직원에 연결된 계정입니다.");
            }
            holder.linkUser(null); // 퇴사 때 비웠어야 할 연결이 남은 경우(기존 데이터·수동 수정): 비워야 재입사 직원에 연결된다 (UNIQUE)
            employeeRepository.flush();
        }
        employee.linkUser(userId);
        employeeRepository.flush(); // updated_at 을 채워 응답에 넣는다 (동시 요청이 UNIQUE 에 걸리면 여기서 409)
        return EmployeeUserIdResponse.from(employee);
    }

    // ===================== 다른 기능에서 쓰는 조회 =====================

    public Employee findEmployee(Long employeeId) {
        return findEmployee(TenantContext.getTenantId(), employeeId);
    }

    /** 발령 확정처럼 직원 행을 바꿀 때: 행 잠금으로 최신 값을 읽는다 (예: 퇴사가 방금 올라온 사진까지 비우도록) */
    // 트랜잭션 밖에서 부르면 바로 오류 (잠금은 트랜잭션이 끝날 때 풀리므로). 읽기 전용 트랜잭션이면 PostgreSQL 이 FOR UPDATE 를 거부하니 쓰기 메서드에서만 부를 것
    @Transactional(propagation = Propagation.MANDATORY)
    public Employee lockEmployee(Long employeeId) {
        return lockEmployee(TenantContext.getTenantId(), employeeId);
    }

    private Employee lockEmployee(UUID tenantId, Long employeeId) {
        return employeeRepository.findWithLockByIdAndTenantId(employeeId, tenantId)
                .orElseThrow(() -> new NotFoundException("직원을 찾을 수 없습니다. id=" + employeeId));
    }

    // ===================== 내부 도우미 =====================

    /**
     * 목록 검색 조건. 조건이 선택적이라 Specification 으로 필요한 것만 붙인다.
     * tenant_id 조건은 어떤 경우에도 빠지지 않도록 맨 먼저 넣는다.
     */
    static Specification<Employee> searchCondition(UUID tenantId, EmployeeSearchCondition c) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));

            if (c.status() != null) {
                predicates.add(cb.equal(root.get("status"), c.status()));
            } else if (!c.includeResigned()) {
                predicates.add(cb.notEqual(root.get("status"), EmployeeStatus.RESIGNED));
            }
            if (StringUtils.hasText(c.employmentTypeCode())) {
                predicates.add(cb.equal(root.get("employmentTypeCode"), c.employmentTypeCode()));
            }
            if (StringUtils.hasText(c.keyword())) {
                String like = "%" + c.keyword().trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.<String>get("name")), like),
                        cb.like(cb.lower(root.<String>get("empNo")), like)));
            }
            if (c.departmentId() != null) {
                // 그 부서에 현재 소속된 직원 ID — 서브쿼리에도 tenant_id 조건
                Subquery<Long> members = query.subquery(Long.class);
                Root<EmployeeAssignment> assignment = members.from(EmployeeAssignment.class);
                members.select(assignment.get("employeeId")).where(
                        cb.equal(assignment.get("tenantId"), tenantId),
                        cb.equal(assignment.get("departmentId"), c.departmentId()),
                        cb.isNull(assignment.get("endDate")));
                predicates.add(root.get("id").in(members));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private void validateWorkCodes(String employmentTypeCode, String jobFamilyCode, String recruitTypeCode, String workplaceCode) {
        commonCodeService.validate(CommonCodeGroups.EMPLOYMENT_TYPE, employmentTypeCode, "직원구분");
        commonCodeService.validate(CommonCodeGroups.JOB_FAMILY, jobFamilyCode, "직종");
        commonCodeService.validate(CommonCodeGroups.RECRUIT_TYPE, recruitTypeCode, "채용방법");
        commonCodeService.validate(CommonCodeGroups.WORKPLACE, workplaceCode, "사업장");
    }

    private EmployeeDetailResponse toDetail(UUID tenantId, Employee employee) {
        EmployeeAssignment main = assignmentRepository
                .findByTenantIdAndEmployeeIdAndAssignTypeAndEndDateIsNull(tenantId, employee.getId(), AssignType.MAIN)
                .orElse(null); // 퇴사자는 소속이 모두 종료돼 없음
        return EmployeeDetailResponse.of(employee, main, organization.loadNames());
    }

    Employee findLinkedEmployee(UUID tenantId, UUID userId) {
        return employeeRepository.findByTenantIdAndUserId(tenantId, userId)
                .filter(e -> !e.isResigned()) // 퇴사 때 비우지만, 기존 데이터·수동 수정으로 남아 있어도 재직자로 내보내지 않는다
                .orElseThrow(() -> new NotFoundException("회원에 연결된 직원이 없습니다. userId=" + userId));
    }

    private Employee findEmployee(UUID tenantId, Long employeeId) {
        return employeeRepository.findByIdAndTenantId(employeeId, tenantId)
                .orElseThrow(() -> new NotFoundException("직원을 찾을 수 없습니다. id=" + employeeId));
    }

    /** 퇴사자는 개인정보를 비운 보관 상태라 더 이상 바꾸지 않는다. 잠금: 퇴사 확정과 겹치면 끝난 뒤 퇴사 상태를 보고 거절 */
    private Employee findModifiable(UUID tenantId, Long employeeId) {
        Employee employee = lockEmployee(tenantId, employeeId);
        if (employee.isResigned()) {
            throw new BusinessException("퇴사한 직원은 수정할 수 없습니다.");
        }
        return employee;
    }
}

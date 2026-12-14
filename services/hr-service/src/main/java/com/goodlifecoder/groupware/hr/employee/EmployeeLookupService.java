package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.dto.PageResponse;
import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeLookupResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeSearchCondition;
import com.goodlifecoder.groupware.hr.employee.dto.LeavePeriodResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 급여·근태가 부르는 직원 조회 (서버 요청 명세서 「급여·근태용 직원 조회」). 화면용 EmployeeService 와 달리 인적사항을 주지 않는다.
 * 회사는 토큰의 tenant_id(TenantContext)로만 정한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EmployeeLookupService {

    public static final int MAX_SIZE = 200;
    private static final List<HistoryType> LEAVE_HISTORY_TYPES = List.of(HistoryType.LEAVE, HistoryType.RETURN, HistoryType.RESIGN);

    private final EmployeeRepository employeeRepository;
    private final EmployeeHistoryRepository historyRepository;
    private final EmployeeService employeeService;
    private final OrganizationReader organization;

    /** 토큰 sub 에 연결된 이 회사 직원 (근태 출퇴근·내 연차). 없으면 404 */
    public EmployeeLookupResponse me(UUID userId) {
        return toResponses(List.of(employeeService.findLinkedEmployee(TenantContext.getTenantId(), userId)), null).getFirst();
    }

    /** 직원 1명 (퇴사자 포함). 없거나 다른 회사면 404 */
    public EmployeeLookupResponse get(Long employeeId) {
        return toResponses(List.of(employeeService.findEmployee(employeeId)), null).getFirst();
    }

    /** id 여러 개: 없는 id·다른 회사 id 는 빼고 한 페이지로 (퇴사자 포함) */
    public PageResponse<EmployeeLookupResponse> byIds(List<Long> ids) {
        if (ids.size() > MAX_SIZE) {
            throw new BusinessException("ids 는 한 번에 최대 " + MAX_SIZE + "개입니다.");
        }
        List<Employee> employees = ids.isEmpty() ? List.of() : new ArrayList<>(
                employeeRepository.findAllByTenantIdAndIdIn(TenantContext.getTenantId(), ids));
        // 목록과 같은 사번순. 보관 기간 지난 퇴사자는 사번이 없어 맨 뒤
        employees.sort(Comparator.comparing(Employee::getEmpNo, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Employee::getId));
        return PageResponse.from(new PageImpl<>(toResponses(employees, null)));
    }

    /**
     * 직원 목록. date 가 있으면 그날 재직한 직원(입사일 ≤ date, 퇴사일 없음 또는 ≥ date)과 그날 휴직 여부.
     * 이때 status·includeResigned 는 무시한다.
     * shortcut: departmentId 는 날짜와 상관없이 "지금" 소속으로 거른다 (date 이후 부서를 옮기거나 퇴사한 사람은 빠짐),
     *           근태가 과거 날짜를 부서별로 다시 계산해야 하면 소속 기간(start_date·end_date)으로 바꾼다
     */
    public PageResponse<EmployeeLookupResponse> list(EmployeeSearchCondition condition, LocalDate date, int page, int size) {
        UUID tenantId = TenantContext.getTenantId();
        Specification<Employee> spec = date == null
                ? EmployeeService.searchCondition(tenantId, condition)
                : EmployeeService.searchCondition(tenantId, new EmployeeSearchCondition(
                        null, true, condition.employmentTypeCode(), condition.departmentId(), condition.keyword()))
                .and(workingOn(date));
        Page<Employee> employees = employeeRepository.findAll(spec, PageRequest.of(page, size, Sort.by("empNo", "id")));
        return PageResponse.from(new PageImpl<>(toResponses(employees.getContent(), date),
                employees.getPageable(), employees.getTotalElements()));
    }

    /** 직원의 휴직 기간 중 [from, to] 와 겹치는 것. 직원이 없으면 404 */
    public List<LeavePeriodResponse> leavePeriods(Long employeeId, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException("from 이 to 보다 늦습니다.");
        }
        employeeService.findEmployee(employeeId); // 다른 회사 직원이면 404
        return leavePeriods(List.of(employeeId)).getOrDefault(employeeId, List.of()).stream()
                .filter(p -> p.overlaps(from, to))
                .toList();
    }

    private List<EmployeeLookupResponse> toResponses(List<Employee> employees, LocalDate date) {
        List<Long> ids = employees.stream().map(Employee::getId).toList();
        Map<Long, EmployeeAssignment> mainByEmployeeId = employeeService.mainAssignments(ids);
        Map<Long, List<LeavePeriodResponse>> leaves = date == null ? Map.of() : leavePeriods(ids);
        OrganizationNames names = organization.loadNames();
        return employees.stream()
                .map(e -> EmployeeLookupResponse.of(e, mainByEmployeeId.get(e.getId()), names,
                        date == null ? null : leaves.getOrDefault(e.getId(), List.of()).stream().anyMatch(p -> p.contains(date))))
                .toList();
    }

    /**
     * 확정취소되지 않은 인사 이력으로 직원별 휴직 기간을 만든다: 휴직(LEAVE) ~ 다음 복직(RETURN) 전날.
     * 휴직 중 퇴사(RESIGN)하면 퇴사일에 끝난다. 끝나지 않았으면 endDate = null.
     */
    private Map<Long, List<LeavePeriodResponse>> leavePeriods(List<Long> employeeIds) {
        Map<Long, List<LeavePeriodResponse>> result = new HashMap<>();
        if (employeeIds.isEmpty()) {
            return result;
        }
        Map<Long, LocalDate> openStart = new HashMap<>();
        for (EmployeeHistory h : historyRepository
                .findAllByTenantIdAndEmployeeIdInAndHistoryTypeInAndCancelledYnOrderByEmployeeIdAscEffectiveDateAscIdAsc(
                        TenantContext.getTenantId(), employeeIds, LEAVE_HISTORY_TYPES, false)) {
            Long employeeId = h.getEmployeeId();
            LocalDate start = openStart.get(employeeId);
            if (h.getHistoryType() == HistoryType.LEAVE) {
                openStart.putIfAbsent(employeeId, h.getEffectiveDate());
            } else if (start != null) {
                LocalDate end = h.getHistoryType() == HistoryType.RETURN ? h.getEffectiveDate().minusDays(1) : h.getEffectiveDate();
                if (!end.isBefore(start)) { // 휴직일에 바로 복직하면 기간 없음
                    result.computeIfAbsent(employeeId, k -> new ArrayList<>()).add(new LeavePeriodResponse(start, end));
                }
                openStart.remove(employeeId);
            }
        }
        openStart.forEach((employeeId, start) ->
                result.computeIfAbsent(employeeId, k -> new ArrayList<>()).add(new LeavePeriodResponse(start, null)));
        return result;
    }

    /** 그날 재직: 입사일 ≤ date, 퇴사일 없음 또는 ≥ date. 보관 기간 지난 퇴사자는 입사일이 비어 빠진다 */
    private static Specification<Employee> workingOn(LocalDate date) {
        return (root, query, cb) -> cb.and(
                cb.lessThanOrEqualTo(root.get("hireDate"), date),
                cb.or(cb.isNull(root.get("resignDate")), cb.greaterThanOrEqualTo(root.get("resignDate"), date)));
    }
}

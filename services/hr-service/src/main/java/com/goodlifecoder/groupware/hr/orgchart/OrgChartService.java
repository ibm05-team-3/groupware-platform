package com.goodlifecoder.groupware.hr.orgchart;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.exception.NotFoundException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.common.util.Keyword;
import com.goodlifecoder.groupware.hr.department.Department;
import com.goodlifecoder.groupware.hr.department.DepartmentRepository;
import com.goodlifecoder.groupware.hr.employee.Employee;
import com.goodlifecoder.groupware.hr.employee.EmployeeAssignment;
import com.goodlifecoder.groupware.hr.employee.EmployeeRepository;
import com.goodlifecoder.groupware.hr.employee.EmployeeService;
import com.goodlifecoder.groupware.hr.employee.OrganizationNames;
import com.goodlifecoder.groupware.hr.employee.OrganizationReader;
import com.goodlifecoder.groupware.hr.orgchart.dto.OrgChartItemRequest;
import com.goodlifecoder.groupware.hr.orgchart.dto.OrgChartItemResponse;
import com.goodlifecoder.groupware.hr.orgchart.dto.OrgChartRequest;
import com.goodlifecoder.groupware.hr.orgchart.dto.OrgChartResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 조직도 화면.
 *
 *  [조직추가]   최상위 부서(회사)만 가진 새 개정판을 만든다
 *  [저장]       드래그로 바꾼 트리 전체를 저장 (미확정만)
 *  [조직확정]   트리를 departments 의 상위부서·순서·부서장에 반영
 *  [확정취소]   가장 최근 확정만 취소 → 그 직전 확정 조직도를 다시 반영
 *  [조직도복사] 이전 확정 조직도 중 하나를 골라 선택한 미확정 개정판의 트리로 가져온다
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrgChartService {

    private final OrgChartRepository chartRepository;
    private final OrgChartItemRepository itemRepository;
    private final DepartmentRepository departmentRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeeService employeeService;
    private final OrganizationReader organization;

    public List<OrgChartResponse> list(String keyword) {
        UUID tenantId = TenantContext.getTenantId();
        return chartRepository.findAllByTenantIdAndUseYnOrderByRevisionDateDescIdDesc(tenantId, true).stream()
                .filter(chart -> Keyword.matches(keyword, chart.getName()))
                .map(OrgChartResponse::from)
                .toList();
    }

    @Transactional
    public List<OrgChartResponse> save(BatchSaveRequest<OrgChartRequest> request) {
        UUID tenantId = TenantContext.getTenantId();
        for (Long id : request.deletedIdsOrEmpty()) {
            // 미확정 조직도만 지울 수 있다. 트리 행도 함께 지운다
            OrgChart chart = findUnconfirmed(tenantId, id);
            itemRepository.deleteAllByTenantIdAndOrgChartId(tenantId, chart.getId());
            chartRepository.delete(chart);
        }
        for (OrgChartRequest row : request.rowsOrEmpty()) {
            if (row.id() == null) {
                OrgChart chart = chartRepository.save(OrgChart.create(tenantId, row.revisionDate(), row.name()));
                snapshotRootDepartments(tenantId, chart.getId());
            } else {
                findUnconfirmed(tenantId, row.id()).update(row.revisionDate(), row.name());
            }
        }
        return list(null);
    }

    /**
     * 조직도복사: 이전에 확정한 조직도(sourceId)의 트리로 선택한 미확정 조직도의 트리를 바꾼다.
     * 그사이 없어지거나 사용 중지된 부서는 빼고(그 하위는 남아 있는 가장 가까운 상위 부서 밑으로), 퇴사한 부서장은 비운다
     * (복사 후 그대로 저장·확정할 수 있게). 하위를 최상위로 올리면 화면이 '회사'(고정)로 봐서 옮기거나 지울 수 없다.
     */
    @Transactional
    public List<OrgChartItemResponse> copyFrom(Long orgChartId, Long sourceId) {
        UUID tenantId = TenantContext.getTenantId();
        findUnconfirmed(tenantId, orgChartId);
        if (!find(tenantId, sourceId).isConfirmedYn()) {
            throw new BusinessException("확정된 조직도만 복사할 수 있습니다.");
        }
        Set<Long> inUse = departmentRepository.findAllByTenantId(tenantId).stream()
                .filter(Department::isUseYn).map(Department::getId).collect(Collectors.toSet());
        List<OrgChartItem> all = itemRepository.findAllByTenantIdAndOrgChartId(tenantId, sourceId);
        Map<Long, Long> parentOf = new HashMap<>(); // 빠진 부서의 상위를 따라 올라가기 위한 원본 트리 (HashMap: 값 null 허용)
        all.forEach(i -> parentOf.put(i.getDepartmentId(), i.getParentDepartmentId()));
        List<OrgChartItem> source = all.stream().filter(i -> inUse.contains(i.getDepartmentId())).toList();
        Set<Long> copied = source.stream().map(OrgChartItem::getDepartmentId).collect(Collectors.toSet());
        List<Long> headIds = source.stream().map(OrgChartItem::getHeadEmployeeId).filter(id -> id != null).distinct().toList();
        // Set.of() 는 contains(null) 에서 예외가 나므로 HashSet (부서장 없는 칸은 null)
        Set<Long> activeHeads = headIds.isEmpty() ? new HashSet<>()
                : employeeRepository.findAllByTenantIdAndIdIn(tenantId, headIds).stream()
                .filter(e -> !e.isResigned()).map(Employee::getId).collect(Collectors.toSet());

        itemRepository.deleteAllByTenantIdAndOrgChartId(tenantId, orgChartId);
        itemRepository.flush(); // (tenant, chart, department) UNIQUE: 지운 뒤 다시 넣기 전에 반영
        // 상위가 빠져 더 위 부서 밑으로 옮긴 부서는 그 부서의 원래 하위들 뒤에 둔다 (같은 순서 번호가 겹치지 않게)
        Map<Long, Integer> lastOrder = new HashMap<>();
        for (OrgChartItem item : source) {
            if (Objects.equals(nearestCopiedAncestor(item.getParentDepartmentId(), parentOf, copied), item.getParentDepartmentId())) {
                lastOrder.merge(item.getParentDepartmentId(), item.getSortOrder(), Math::max); // HashMap: 최상위(null) 키 허용
            }
        }
        for (OrgChartItem item : source) {
            Long parent = nearestCopiedAncestor(item.getParentDepartmentId(), parentOf, copied);
            int sortOrder = Objects.equals(parent, item.getParentDepartmentId())
                    ? item.getSortOrder()
                    : lastOrder.merge(parent, 0, (last, ignored) -> last + 1);
            Long head = activeHeads.contains(item.getHeadEmployeeId()) ? item.getHeadEmployeeId() : null;
            itemRepository.save(OrgChartItem.create(tenantId, orgChartId, item.getDepartmentId(), parent, sortOrder, head));
        }
        return items(orgChartId);
    }

    /** 상위 부서가 복사에서 빠졌으면 그 위로 계속 올라가 복사되는 첫 부서. 끝까지 없으면 null(최상위) */
    private static Long nearestCopiedAncestor(Long parentId, Map<Long, Long> parentOf, Set<Long> copied) {
        Long current = parentId;
        // 단계 수를 원본 크기로 제한: 데이터가 꼬여 순환이 있어도 끝나게
        for (int step = 0; current != null && !copied.contains(current) && step <= parentOf.size(); step++) {
            current = parentOf.get(current);
        }
        return current != null && copied.contains(current) ? current : null;
    }

    // ===================== 세부 트리 =====================

    public List<OrgChartItemResponse> items(Long orgChartId) {
        UUID tenantId = TenantContext.getTenantId();
        find(tenantId, orgChartId);
        return toTree(tenantId, itemRepository.findAllByTenantIdAndOrgChartId(tenantId, orgChartId));
    }

    /**
     * 트리 전체 저장 (미확정만). 드래그 한 번에 여러 부서의 상위·순서가 함께 바뀌므로 통째로 교체한다.
     * 미확정 조직도의 칸은 확정 전 작업 데이터라 다른 곳이 참조하지 않아 지우고 다시 만든다.
     */
    @Transactional
    public List<OrgChartItemResponse> saveItems(Long orgChartId, List<OrgChartItemRequest> rows) {
        UUID tenantId = TenantContext.getTenantId();
        findUnconfirmed(tenantId, orgChartId);
        validateTree(tenantId, rows);

        itemRepository.deleteAllByTenantIdAndOrgChartId(tenantId, orgChartId);
        itemRepository.flush(); // (tenant, chart, department) UNIQUE: 지운 뒤 다시 넣기 전에 반영
        for (OrgChartItemRequest row : rows) {
            itemRepository.save(OrgChartItem.create(tenantId, orgChartId, row.departmentId(),
                    row.parentDepartmentId(), row.sortOrder(), row.headEmployeeId()));
        }
        return items(orgChartId);
    }

    // ===================== 확정 =====================

    @Transactional
    public OrgChartResponse confirm(Long orgChartId) {
        UUID tenantId = TenantContext.getTenantId();
        OrgChart chart = findUnconfirmed(tenantId, orgChartId);
        List<OrgChartItem> items = itemRepository.findAllByTenantIdAndOrgChartId(tenantId, orgChartId);
        if (items.isEmpty()) {
            throw new BusinessException("조직도에 부서가 없습니다.");
        }
        applyToDepartments(tenantId, items);
        chart.confirm(OffsetDateTime.now());
        return OrgChartResponse.from(chart);
    }

    /** 가장 최근에 확정한 조직도만 취소할 수 있다. 취소하면 그 직전 확정 조직도를 다시 반영한다 */
    @Transactional
    public void cancelConfirm(Long orgChartId) {
        UUID tenantId = TenantContext.getTenantId();
        OrgChart chart = find(tenantId, orgChartId);
        if (!chart.isConfirmedYn()) {
            throw new BusinessException("확정된 조직도가 아닙니다.");
        }
        List<OrgChart> confirmed = chartRepository.findAllByTenantIdAndUseYnAndConfirmedYnOrderByConfirmedAtDesc(tenantId, true, true);
        if (!confirmed.getFirst().getId().equals(chart.getId())) {
            throw new BusinessException("가장 최근에 확정한 조직도만 확정취소할 수 있습니다.");
        }
        chart.cancelConfirm();
        if (confirmed.size() > 1) {
            applyToDepartments(tenantId, itemRepository.findAllByTenantIdAndOrgChartId(tenantId, confirmed.get(1).getId()));
        }
    }

    // ===================== 내부 도우미 =====================

    /** 조직도 칸 → 부서 테이블 (상위부서·순서·부서장). 그 사이 사용 중지된 부서는 건너뛴다 */
    private void applyToDepartments(UUID tenantId, List<OrgChartItem> items) {
        Map<Long, Department> departments = departmentRepository.findAllByTenantId(tenantId).stream()
                .collect(Collectors.toMap(Department::getId, Function.identity()));
        for (OrgChartItem item : items) {
            Department department = departments.get(item.getDepartmentId());
            if (department != null && department.isUseYn()) {
                department.changeStructure(item.getParentDepartmentId(), item.getSortOrder(), item.getHeadEmployeeId());
            }
        }
    }

    /**
     * 새 개정판의 시작점 = 최상위 부서(회사)만. 하위 부서는 우클릭 추가나 [조직도복사] 로 채운다.
     * 부서코드 화면에서 새로 만든 부서도 아직 조직도에 배치되지 않아 상위 부서가 비어 있다 → 최상위로 오인하지 않도록
     * 가장 최근 확정 조직도의 최상위 부서만 넣는다. 확정 조직도가 없으면(처음 설정) 상위 부서 없는 부서 전부.
     * 확정 조직도의 최상위 부서가 하나도 안 남았으면 하위 부서를 거느린 최상위 부서(없으면 상위 없는 부서 전부).
     */
    private void snapshotRootDepartments(UUID tenantId, Long orgChartId) {
        Set<Long> confirmedRoots = chartRepository
                .findAllByTenantIdAndUseYnAndConfirmedYnOrderByConfirmedAtDesc(tenantId, true, true).stream()
                .findFirst()
                .map(chart -> itemRepository.findAllByTenantIdAndOrgChartId(tenantId, chart.getId()).stream()
                        .filter(item -> item.getParentDepartmentId() == null)
                        .map(OrgChartItem::getDepartmentId)
                        .collect(Collectors.toSet()))
                .orElse(null);
        List<Department> all = departmentRepository.findAllByTenantId(tenantId);
        List<Department> roots = all.stream()
                .filter(d -> d.isUseYn() && d.getParentDepartmentId() == null)
                .toList();
        List<Department> picked = roots.stream()
                .filter(d -> confirmedRoots == null || confirmedRoots.contains(d.getId()))
                .toList();
        if (picked.isEmpty() && confirmedRoots != null) {
            // 확정 조직도의 회사 부서가 그 뒤 사용 중지돼 하나도 안 남으면 빈 조직도라 부서를 넣을 방법이 없다.
            // 하위 부서를 거느린 최상위 부서(= 실제 회사)로 시작한다. 아직 배치 안 한 새 부서(하위 없음)는 회사로 오인하지 않게 뺀다.
            // 그런 부서도 없으면 상위 없는 사용 중 부서 전부
            Set<Long> parents = all.stream().filter(Department::isUseYn).map(Department::getParentDepartmentId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            List<Department> companies = roots.stream().filter(d -> parents.contains(d.getId())).toList();
            picked = companies.isEmpty() ? roots : companies;
        }
        for (Department d : picked) {
            itemRepository.save(OrgChartItem.create(tenantId, orgChartId, d.getId(), d.getParentDepartmentId(),
                    d.getSortOrder(), d.getHeadEmployeeId()));
        }
    }

    /**
     * 트리 검사:
     *  - 부서·부서장은 우리 회사 것 (다른 회사 ID 차단), 부서장은 재직자
     *  - 한 부서는 한 번만, 상위 부서는 같은 조직도 안에 있어야 함
     *  - 순환 금지 (A 밑에 B, B 밑에 A)
     */
    private void validateTree(UUID tenantId, List<OrgChartItemRequest> rows) {
        Map<Long, Long> parentOf = new HashMap<>();
        for (OrgChartItemRequest row : rows) {
            if (parentOf.containsKey(row.departmentId())) {
                throw new BusinessException("같은 부서가 조직도에 두 번 있습니다. id=" + row.departmentId());
            }
            parentOf.put(row.departmentId(), row.parentDepartmentId());
        }
        Set<Long> tenantDepartments = departmentRepository.findAllByTenantId(tenantId).stream()
                .filter(Department::isUseYn).map(Department::getId).collect(Collectors.toSet());
        for (OrgChartItemRequest row : rows) {
            if (!tenantDepartments.contains(row.departmentId())) {
                throw new BusinessException("존재하지 않거나 사용 중지된 부서입니다. id=" + row.departmentId());
            }
            if (row.parentDepartmentId() != null && !parentOf.containsKey(row.parentDepartmentId())) {
                throw new BusinessException("상위 부서가 조직도에 없습니다. id=" + row.parentDepartmentId());
            }
            Set<Long> visited = new HashSet<>();
            Long cursor = row.parentDepartmentId();
            while (cursor != null) {
                if (cursor.equals(row.departmentId()) || !visited.add(cursor)) {
                    throw new BusinessException("부서가 자기 하위 부서 밑으로 들어갈 수 없습니다. id=" + row.departmentId());
                }
                cursor = parentOf.get(cursor);
            }
        }
        List<Long> headIds = rows.stream().map(OrgChartItemRequest::headEmployeeId).filter(id -> id != null).distinct().toList();
        if (!headIds.isEmpty()) {
            List<Employee> heads = employeeRepository.findAllByTenantIdAndIdIn(tenantId, headIds);
            if (heads.size() != headIds.size() || heads.stream().anyMatch(Employee::isResigned)) {
                throw new BusinessException("부서장은 우리 회사의 재직 직원이어야 합니다.");
            }
        }
    }

    /** 평평한 칸 목록 → 트리 순서(부모 다음 자식, 형제는 sortOrder) + depth */
    private List<OrgChartItemResponse> toTree(UUID tenantId, List<OrgChartItem> items) {
        Map<Long, Department> departments = departmentRepository.findAllByTenantId(tenantId).stream()
                .collect(Collectors.toMap(Department::getId, Function.identity()));
        List<Long> headIds = items.stream().map(OrgChartItem::getHeadEmployeeId).filter(id -> id != null).distinct().toList();
        Map<Long, Employee> heads = headIds.isEmpty() ? Map.of()
                : employeeRepository.findAllByTenantIdAndIdIn(tenantId, headIds).stream()
                .collect(Collectors.toMap(Employee::getId, Function.identity()));
        Map<Long, EmployeeAssignment> headMains = employeeService.mainAssignments(headIds);
        OrganizationNames names = organization.loadNames();

        Set<Long> inChart = items.stream().map(OrgChartItem::getDepartmentId).collect(Collectors.toSet());
        Map<Long, List<OrgChartItem>> children = new HashMap<>();
        List<OrgChartItem> roots = new ArrayList<>();
        for (OrgChartItem item : items) {
            if (item.getParentDepartmentId() == null || !inChart.contains(item.getParentDepartmentId())) {
                roots.add(item);
            } else {
                children.computeIfAbsent(item.getParentDepartmentId(), k -> new ArrayList<>()).add(item);
            }
        }
        Comparator<OrgChartItem> order = Comparator.comparingInt(OrgChartItem::getSortOrder)
                .thenComparing(i -> departments.get(i.getDepartmentId()).getCode());
        List<OrgChartItemResponse> result = new ArrayList<>();
        roots.sort(order);
        for (OrgChartItem root : roots) {
            walk(root, 0, children, order, departments, heads, headMains, names, result);
        }
        return result;
    }

    private void walk(OrgChartItem item, int depth, Map<Long, List<OrgChartItem>> children, Comparator<OrgChartItem> order,
                      Map<Long, Department> departments, Map<Long, Employee> heads,
                      Map<Long, EmployeeAssignment> headMains, OrganizationNames names, List<OrgChartItemResponse> result) {
        Department d = departments.get(item.getDepartmentId());
        Employee head = item.getHeadEmployeeId() == null ? null : heads.get(item.getHeadEmployeeId());
        EmployeeAssignment headMain = head == null ? null : headMains.get(head.getId());
        result.add(new OrgChartItemResponse(d.getId(), d.getCode(), d.getName(), item.getParentDepartmentId(),
                item.getSortOrder(), depth, item.getHeadEmployeeId(),
                head == null ? null : head.getEmpNo(), head == null ? null : head.getName(),
                headMain == null ? null : names.position(headMain.getPositionId()), d.isUseYn()));
        List<OrgChartItem> kids = new ArrayList<>(children.getOrDefault(item.getDepartmentId(), List.of()));
        kids.sort(order);
        for (OrgChartItem kid : kids) {
            walk(kid, depth + 1, children, order, departments, heads, headMains, names, result);
        }
    }

    private OrgChart find(UUID tenantId, Long orgChartId) {
        return chartRepository.findByIdAndTenantIdAndUseYn(orgChartId, tenantId, true)
                .orElseThrow(() -> new NotFoundException("조직도를 찾을 수 없습니다. id=" + orgChartId));
    }

    private OrgChart findUnconfirmed(UUID tenantId, Long orgChartId) {
        OrgChart chart = find(tenantId, orgChartId);
        if (chart.isConfirmedYn()) {
            throw new BusinessException("확정된 조직도는 수정할 수 없습니다. 먼저 확정취소하세요.");
        }
        return chart;
    }
}

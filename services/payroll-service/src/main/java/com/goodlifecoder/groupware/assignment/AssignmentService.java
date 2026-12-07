package com.goodlifecoder.groupware.assignment;

import com.goodlifecoder.groupware.employee.EmployeeQueryPort;
import com.goodlifecoder.groupware.employee.EmployeeQueryPort.Employee;
import com.goodlifecoder.groupware.employee.EmployeeQueryPort.Filter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** HR 직원 원본과 급여 DB의 같은 회사 배정을 화면 응답으로 합친다. */
@Service
public class AssignmentService {
  private static final int HR_PAGE_SIZE = EmployeeQueryPort.MAX_REQUEST_SIZE;
  private static final int FILTER_LIMIT = 2000;
  private final EmployeeQueryPort employees;
  private final AssignmentRepository repository;

  public AssignmentService(EmployeeQueryPort employees, AssignmentRepository repository) {
    this.employees = employees;
    this.repository = repository;
  }

  /** 일반 목록은 HR 페이지를 유지하고, 급여 상태를 선택하면 최대 2,000명을 모아 다시 페이지를 나눈다. */
  public AssignmentView.Page list(UUID tenant, Filter filter, String status, int page, int size) {
    var errors = new ArrayList<AssignmentProblem.FieldError>();
    AssignmentView.Status selected = null;
    if (status != null) {
      try {
        selected = AssignmentView.Status.valueOf(status);
      } catch (IllegalArgumentException exception) {
        errors.add(new AssignmentProblem.FieldError("status", "INVALID_VALUE"));
      }
    }
    if (page < 0) errors.add(new AssignmentProblem.FieldError("page", "INVALID_VALUE"));
    if (size < 1 || size > 100) errors.add(new AssignmentProblem.FieldError("size", "INVALID_VALUE"));
    if (!errors.isEmpty()) throw AssignmentProblem.invalid(errors);

    // 1) 급여 상태가 없으면 HR가 나눈 페이지에 현재 배정만 붙인다.
    if (selected == null) {
      var result = employees.list(tenant, filter, page, size);
      return new AssignmentView.Page(summaries(tenant, result.content()), page, size,
          result.totalElements(), result.totalPages());
    }
    // 2) 급여 상태를 DB에서 계산하는 경우 HR 전체 조건 결과를 읽어 다시 페이지를 나눈다.
    var all = new ArrayList<Employee>();
    int hrPage = 0;
    EmployeeQueryPort.Page result;
    do {
      result = employees.list(tenant, filter, hrPage++, HR_PAGE_SIZE);
      if (result.totalElements() > FILTER_LIMIT || all.size() + result.content().size() > FILTER_LIMIT
          || result.totalPages() > FILTER_LIMIT / HR_PAGE_SIZE) {
        throw AssignmentProblem.badRequest("TOO_MANY_EMPLOYEES", "부서 등 조건을 더 좁혀 주세요.");
      }
      all.addAll(result.content());
    } while (hrPage < result.totalPages());

    var wanted = selected;
    var matches = summaries(tenant, all).stream().filter(row -> row.status() == wanted).toList();
    int from = (int) Math.min((long) page * size, matches.size());
    return new AssignmentView.Page(matches.subList(from, Math.min(from + size, matches.size())),
        page, size, matches.size(), (matches.size() + size - 1) / size);
  }

  /** HR에서 토큰 회사 직원을 확인한 뒤 현재 배정과 종료 이력을 같은 DB 시점으로 읽는다. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AssignmentView.Detail detail(UUID tenant, long employeeId) {
    return detailFor(tenant, requireEmployee(tenant, employeeId));
  }

  /** HR 상세를 먼저 확인해 조회와 저장 모두 같은 404로 응답한다. */
  Employee requireEmployee(UUID tenant, long id) {
    return employees.findById(tenant, id).orElseThrow(AssignmentProblem::employeeNotFound);
  }

  /** 확인한 HR 직원의 급여 데이터를 읽는다. 저장 응답에서는 같은 트랜잭션의 변경을 읽는다. */
  AssignmentView.Detail detailFor(UUID tenant, Employee employee) {
    AssignmentView.Current current = null;
    var history = new ArrayList<AssignmentView.History>();
    for (var row : repository.history(tenant, employee.id())) {
      if (row.endDate() == null) {
        current = new AssignmentView.Current(row.id(), row.structureId(), row.inputMode(), row.baseAmount(),
            row.startDate(), null, row.taxFamilyCount(), row.taxChildCount(), row.withholdingRate(),
            row.pension(), row.health(), row.employment(), row.acquired(), row.lost(),
            repository.items(tenant, row.id()), row.remark(), row.version());
      } else {
        history.add(new AssignmentView.History(row.id(), row.structureName(), row.inputMode(), row.baseAmount(),
            row.startDate(), row.endDate()));
      }
    }
    return new AssignmentView.Detail(employee, current, history);
  }

  /** HR 직원 순서를 유지하고 가입 보험의 취득일 유무로 급여 상태를 계산한다. */
  private List<AssignmentView.Summary> summaries(UUID tenant, List<Employee> employees) {
    var rows = currentRows(tenant, employees.stream().map(Employee::id).toList());
    return employees.stream().map(employee -> {
      var row = rows.get(employee.id());
      return new AssignmentView.Summary(employee.id(), employee.empNo(), employee.name(), employee.departmentName(),
          employee.gradeName(), employee.status(), employee.hireDate(), row == null ? null : row.id(),
          row == null ? null : row.structureId(), row == null ? null : row.structureName(),
          row == null ? null : row.inputMode(), row == null ? null : row.baseAmount(), status(row));
    }).toList();
  }

  /** 대시보드에 HR이 확인한 재직·휴직 직원의 배정 상태 개수만 전달한다. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public StatusCounts countCurrentStatuses(UUID tenant, List<Long> employeeIds) {
    long unassigned = 0;
    long missingInfo = 0;
    for (int start = 0; start < employeeIds.size(); start += HR_PAGE_SIZE) {
      var page = employeeIds.subList(start, Math.min(start + HR_PAGE_SIZE, employeeIds.size()));
      var rows = currentRows(tenant, page);
      for (long id : page) {
        switch (status(rows.get(id))) {
          case UNASSIGNED -> unassigned++;
          case MISSING_INFO -> missingInfo++;
          case ASSIGNED -> { }
        }
      }
    }
    return new StatusCounts(unassigned, missingInfo);
  }

  public record StatusCounts(long unassigned, long missingInfo) {}

  private Map<Long, AssignmentRepository.Row> currentRows(UUID tenant, List<Long> ids) {
    return repository.current(tenant, ids).stream()
        .collect(Collectors.toMap(AssignmentRepository.Row::employeeId, Function.identity()));
  }

  /** 직원별 급여 목록과 대시보드에서 현재 배정·보험 취득일을 같은 기준으로 판정한다. */
  private AssignmentView.Status status(AssignmentRepository.Row row) {
    if (row == null) return AssignmentView.Status.UNASSIGNED;
    return row.acquired() == null && (row.pension() || row.health() || row.employment())
        ? AssignmentView.Status.MISSING_INFO : AssignmentView.Status.ASSIGNED;
  }
}

package com.goodlifecoder.groupware.employee;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponseException;

/** 로컬 단독 실행에서 EmployeeQueryPort에 테스트 회사의 고정 직원만 제공한다. */
@Component
@Profile("local & !prod & !production")
@ConditionalOnProperty(name = "payroll.employee.source", havingValue = "local")
public class LocalEmployeeAdapter implements EmployeeQueryPort {
  static final UUID TEST_TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID TEST_MEMBER = UUID.fromString("33333333-3333-3333-3333-333333333333");
  private static final List<Employee> EMPLOYEES = List.of(
      employee(1001, "김하늘", "ACTIVE", 10L, "개발팀", "20"),
      employee(1002, "이바다", "ACTIVE", 10L, "개발팀", "30"),
      employee(1003, "박나무", "ACTIVE", 20L, "운영팀", "20"),
      employee(1004, "최봄", "ACTIVE", 20L, "운영팀", "30"),
      employee(1005, "정가을", "ON_LEAVE", 10L, "개발팀", "20"),
      employee(1006, "한겨울", "RESIGNED", null, null, "20"));

  /** 테스트 회사에서 HR 목록과 같은 필터 및 0부터 시작하는 페이지를 제공한다. */
  @Override
  public Page list(UUID tenant, Filter filter, int page, int size) {
    int pageSize = Math.clamp(size, 1, MAX_REQUEST_SIZE);
    int pageNumber = Math.max(page, 0);
    String keyword = filter.keyword() == null ? "" : filter.keyword().strip().toLowerCase(Locale.ROOT);
    var matches = employees(tenant).stream()
        .filter(employee -> filter.status() == null ? !"RESIGNED".equals(employee.status())
            : filter.status().name().equals(employee.status()))
        .filter(employee -> filter.departmentId() == null || filter.departmentId().equals(employee.departmentId()))
        .filter(employee -> filter.employmentTypeCode() == null
            || filter.employmentTypeCode().equals(employee.employmentTypeCode()))
        .filter(employee -> keyword.isEmpty() || matchesKeyword(employee.empNo(), keyword)
            || matchesKeyword(employee.name(), keyword))
        .toList();
    int from = (int) Math.min((long) pageNumber * pageSize, matches.size());
    return new Page(matches.subList(from, Math.min(from + pageSize, matches.size())),
        pageNumber, pageSize, matches.size(), (matches.size() + pageSize - 1) / pageSize);
  }

  /** 테스트 회사의 고정 직원 상세를 찾아 저장 전 존재 검사에 전달한다. */
  @Override
  public Optional<Employee> findById(UUID tenant, long id) {
    return employees(tenant).stream().filter(employee -> employee.id() == id).findFirst();
  }

  /** 테스트 회사 안에서 토큰에 연결된 고정 직원만 반환한다. */
  @Override
  public Optional<Employee> findMe(UUID tenant, String subject) {
    return employees(tenant).stream()
        .filter(e -> e.userId() != null && e.userId().toString().equals(subject)).findFirst();
  }

  /** 입·퇴사일을 포함한 날짜 경계로 조회하고 정가을 직원의 휴직 상태를 재현한다. */
  @Override
  public List<Employee> findOnDate(UUID tenant, LocalDate date) {
    return employees(tenant).stream().filter(e -> e.hireDate() != null && !e.hireDate().isAfter(date)
        && (e.resignDate() == null || !e.resignDate().isBefore(date)))
        .map(e -> new Employee(e.id(), e.userId(), e.empNo(), e.name(), e.status(), e.hireDate(), e.resignDate(),
            e.departmentId(), e.departmentName(), e.positionId(), e.positionName(), e.gradeId(), e.gradeName(),
            e.employmentTypeCode(), e.id() == 1005)).toList();
  }

  /** HR 한 요청의 한도를 재현하고 퇴사자를 포함해 해당 회사에 존재하는 직원만 반환한다. */
  @Override
  public List<Employee> findByIds(UUID tenant, List<Long> ids) {
    if (ids.size() > MAX_REQUEST_SIZE) {
      var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "직원 ID는 한 번에 최대 200개입니다.");
      problem.setProperty("code", "VALIDATION_FAILED");
      problem.setProperty("errors", List.of(Map.of("field", "employeeIds", "code", "INVALID_VALUE")));
      throw new ErrorResponseException(HttpStatus.BAD_REQUEST, problem, null);
    }
    return employees(tenant).stream().filter(employee -> ids.contains(employee.id())).toList();
  }

  private List<Employee> employees(UUID tenant) {
    return TEST_TENANT.equals(tenant) ? EMPLOYEES : List.of();
  }

  private boolean matchesKeyword(String value, String keyword) {
    return value != null && value.toLowerCase(Locale.ROOT).contains(keyword);
  }

  private static Employee employee(long id, String name, String status, Long departmentId,
      String departmentName, String employmentType) {
    return new Employee(id, id == 1001 ? TEST_MEMBER : null, "E" + id, name, status, LocalDate.of(2024, 3, 2),
        "RESIGNED".equals(status) ? LocalDate.of(2026, 10, 31) : null,
        departmentId, departmentName, departmentId == null ? null : 1L,
        departmentId == null ? null : "팀원", 1L, "사원", employmentType);
  }
}

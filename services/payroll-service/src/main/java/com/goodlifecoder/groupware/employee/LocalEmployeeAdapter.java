package com.goodlifecoder.groupware.employee;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 로컬 단독 실행에서 EmployeeQueryPort에 테스트 회사의 고정 직원만 제공한다. */
@Component
@Profile("local & !prod & !production")
@ConditionalOnProperty(name = "payroll.employee.source", havingValue = "local")
public class LocalEmployeeAdapter implements EmployeeQueryPort {
  static final UUID TEST_TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final List<Employee> EMPLOYEES = List.of(
      employee(1001, "김하늘", "ACTIVE", 10, "개발팀", "REGULAR"),
      employee(1002, "이바다", "ACTIVE", 10, "개발팀", "CONTRACT"),
      employee(1003, "박나무", "ACTIVE", 20, "운영팀", "REGULAR"),
      employee(1004, "최봄", "ACTIVE", 20, "운영팀", "CONTRACT"),
      employee(1005, "정가을", "ON_LEAVE", 10, "개발팀", "REGULAR"),
      employee(1006, "한겨울", "RESIGNED", 20, "운영팀", "REGULAR"));

  /** 테스트 회사에서 HR 목록과 같은 필터 및 0부터 시작하는 페이지를 제공한다. */
  @Override
  public Page list(UUID tenant, Filter filter, int page, int size) {
    String keyword = filter.keyword() == null ? "" : filter.keyword().strip().toLowerCase(Locale.ROOT);
    var matches = employees(tenant).stream()
        .filter(employee -> !"RESIGNED".equals(employee.status()))
        .filter(employee -> filter.departmentId() == null || filter.departmentId().equals(employee.departmentId()))
        .filter(employee -> filter.employmentTypeCode() == null
            || filter.employmentTypeCode().equals(employee.employmentTypeCode()))
        .filter(employee -> employee.empNo().toLowerCase(Locale.ROOT).contains(keyword)
            || employee.name().toLowerCase(Locale.ROOT).contains(keyword))
        .toList();
    int from = (int) Math.min((long) page * size, matches.size());
    return new Page(matches.subList(from, Math.min(from + size, matches.size())),
        matches.size(), (matches.size() + size - 1) / size);
  }

  /** 테스트 회사의 고정 직원 상세를 찾아 저장 전 존재 검사에 전달한다. */
  @Override
  public Optional<Employee> findById(UUID tenant, long id) {
    return employees(tenant).stream().filter(employee -> employee.id() == id).findFirst();
  }

  /** 일괄 요청에서 요청한 직원만 반환한다. */
  @Override
  public List<Employee> findByIds(UUID tenant, List<Long> ids) {
    return employees(tenant).stream().filter(employee -> ids.contains(employee.id())).toList();
  }

  private List<Employee> employees(UUID tenant) {
    return TEST_TENANT.equals(tenant) ? EMPLOYEES : List.of();
  }

  private static Employee employee(long id, String name, String status, long departmentId,
      String departmentName, String employmentType) {
    return new Employee(id, null, "E" + id, name, status, LocalDate.of(2024, 3, 2),
        "RESIGNED".equals(status) ? LocalDate.of(2026, 10, 31) : null,
        departmentId, departmentName, 1L, "팀원", 1L, "사원", employmentType);
  }
}

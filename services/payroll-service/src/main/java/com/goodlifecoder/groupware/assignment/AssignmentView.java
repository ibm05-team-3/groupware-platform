package com.goodlifecoder.groupware.assignment;

import com.goodlifecoder.groupware.employee.EmployeeQueryPort.Employee;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 직원 목록의 배정 요약, 오른쪽 폼과 이력에 필요한 응답을 정의한다. */
public final class AssignmentView {
  private AssignmentView() {}

  public record Page(List<Summary> content, int page, int size, long totalElements, int totalPages) {}

  public record Summary(long employeeId, String empNo, String name, String departmentName,
      String gradeName, String employeeStatus, LocalDate hireDate, Long assignmentId, Long structureId,
      String structureName, String inputMode, BigDecimal baseAmount, Status status) {}

  public enum Status { UNASSIGNED, MISSING_INFO, ASSIGNED }

  public record Detail(Employee employee, Current current, List<History> history) {}

  public record BulkResult(int assigned) {}

  public record Current(long assignmentId, long structureId, String inputMode, BigDecimal baseAmount,
      LocalDate startDate, LocalDate endDate, int taxFamilyCount, int taxChildCount, int withholdingRate,
      boolean pension, boolean health, boolean employment, LocalDate insuranceAcquiredDate,
      LocalDate insuranceLostDate, List<Item> items, String remark, int version) {}

  public record Item(long elementId, String elementName, String action, BigDecimal amount) {}

  public record History(long assignmentId, String structureName, String inputMode,
      BigDecimal baseAmount, LocalDate startDate, LocalDate endDate) {}
}

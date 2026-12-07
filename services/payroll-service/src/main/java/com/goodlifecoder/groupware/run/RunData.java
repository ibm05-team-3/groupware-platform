package com.goodlifecoder.groupware.run;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.goodlifecoder.groupware.employee.EmployeeQueryPort.Employee;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/** 정산 저장소와 화면 응답에 필요한 정산·직원·금액 데이터. */
final class RunData {
  private RunData() {}

  enum Step { TARGET, ATTENDANCE, REVIEW, CONFIRMED, SENT }

  record Run(long id, String runType, String extraKind, String name, YearMonth month, LocalDate payDate,
      LocalDate from, LocalDate to, Long structureId, Step status, int headcount,
      long payment, long deduction, long net, OffsetDateTime confirmedAt, int version) {
    RunTypePolicy policy() { return RunTypePolicy.valueOf(runType); }
  }

  record Structure(long id, String payDayRule, int startDay) {}
  record Dates(LocalDate payDate, LocalDate from, LocalDate to) {}
  record AssignmentRef(long id, long structureId) {}
  record Person(String empNo, String name, Long departmentId, String departmentName, String gradeName, String positionName) {
    static Person initial(Employee employee) {
      return new Person(employee.empNo() == null ? "-" : employee.empNo(),
          employee.name() == null ? "(정보 없음)" : employee.name(), employee.departmentId(),
          employee.departmentName(), employee.gradeName(), employee.positionName());
    }

    Person refresh(Employee employee) {
      return new Person(orOld(employee.empNo(), empNo), orOld(employee.name(), name),
          orOld(employee.departmentId(), departmentId), orOld(employee.departmentName(), departmentName),
          orOld(employee.gradeName(), gradeName), orOld(employee.positionName(), positionName));
    }

    private static <T> T orOld(T value, T old) {
      return value == null ? old : value;
    }
  }

  record Attendance(BigDecimal workDays, BigDecimal workHours, BigDecimal overtimeHours,
      BigDecimal nightHours, BigDecimal holidayHours) {
    boolean missing() { return workDays == null && workHours == null; }
  }

  record Line(long id, long employeeId, Long assignmentId, Person person, boolean included, String excludeReason,
      Attendance attendance, boolean attendanceMissing, long payment, long deduction, long net,
      BigDecimal changeRate, int version) {
    boolean largeChange() { return included && changeRate != null && changeRate.abs().compareTo(BigDecimal.valueOf(5)) >= 0; }
    boolean warning() { return assignmentId == null || included && attendanceMissing || largeChange(); }
  }

  record Element(long id, String code, String name, String kind, boolean taxable, boolean system, Long nontaxLimit,
      String calcType, Long defaultAmount, BigDecimal rate, Long personalAmount, int sortOrder) {
    boolean payment() { return "PAYMENT".equals(kind); }
  }

  record Item(long id, long lineId, Element element, long calculated, long amount, String detail,
      boolean edited, String reason, UUID editedBy, int version) {
    Item input(long amount) {
      return new Item(id, lineId, element, calculated, amount, detail, false, null, null, version);
    }

    Item edit(long amount, String reason, UUID actor) {
      return new Item(id, lineId, element, calculated, amount, detail, true, reason, actor, version);
    }
  }

  record PayForm(String mode, long base, boolean pension, boolean health, boolean employment,
      LocalDate acquired, LocalDate lost, int family, int children, int ratio) {}

  // MVC DEBUG 로그가 정산 응답의 이름·금액과 그리드 셀을 출력하지 않도록 요약 문자열만 제공한다.
  record Page(List<ListEntry> content, int page, int size, long totalElements, long totalPages) {
    @Override public String toString() { return "Page[page=" + page + ", size=" + size + "]"; }
  }
  record ListEntry(long runId, String runType, String extraKind, String name, YearMonth payMonth, LocalDate payDate,
      int headcount, long totalPayment, long totalDeduction, long totalNet, Step status, OffsetDateTime confirmedAt) {}
  record Detail(long runId, String runType, String extraKind, String name, YearMonth payMonth, LocalDate payDate,
      LocalDate periodFrom, LocalDate periodTo, Long structureId, Step status, Summary summary,
      List<Column> elements, List<StepLog> stepLogs, int version) {
    @Override public String toString() { return "Detail[runId=" + runId + ", status=" + status + "]"; }
  }
  record Summary(int headcount, long totalPayment, long totalDeduction, long totalNet, Long prevTotalNet, Warnings warnings) {}
  record Warnings(long unassigned, long attendanceMissing, long largeChange, long amountMissing) {}
  record Column(long elementId, String name, String kind, int sortOrder) {}
  record StepLog(Step step, String action, String reason, UUID actedBy, OffsetDateTime actedAt) {}
  record Lines(List<LineView> content) {
    @Override public String toString() { return "Lines[count=" + content.size() + "]"; }
  }
  record LineView(long lineId, long employeeId, Long assignmentId, String empNo, String employeeName,
      Long departmentId, String departmentName, String gradeName, String positionName, boolean included,
      String excludeReason, BigDecimal workDays, BigDecimal workHours, BigDecimal overtimeHours,
      BigDecimal nightHours, BigDecimal holidayHours, boolean attendanceMissing, long totalPayment,
      long totalDeduction, long totalNet, BigDecimal changeRate,
      @JsonInclude(JsonInclude.Include.NON_NULL) List<ItemView> items, int version) {}
  record ItemView(long elementId, String name, String kind, long calculatedAmount, long amount,
      String calcDetail, boolean edited, String editReason) {}
}

package com.goodlifecoder.groupware.payslip;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;

/** 확정 정산의 원본, 발급 시 고정하는 JSON, 화면 응답을 정의한다. */
final class PayslipData {
  private PayslipData() {}

  record Run(long id, String status, String runType, String extraKind, String name, YearMonth month, LocalDate date,
      LocalDate from, LocalDate to, int version) {
    boolean extra() { return "EXTRA".equals(runType); }
  }
  record Source(long id, long employeeId, Employee employee, Attendance attendance,
      Long payment, Long deduction, Long net, String footer, boolean issued) {}
  record LineItem(long lineId, String name, String kind, long amount, String calcType, String detail, String formula) {}
  record Employee(String empNo, String name, String departmentName, String gradeName, String positionName) {}
  record Attendance(BigDecimal workDays, BigDecimal workHours, BigDecimal overtimeHours,
      BigDecimal nightHours, BigDecimal holidayHours) {}
  record Value(String name, long amount) {}
  record Method(String name, String formula) {}

  /** 발급 이후 정산·체계·급여 항목에 관계없이 이 JSON만으로 명세서 본문을 재현한다. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  record Snapshot(String slipNo, String companyName, Employee employee, YearMonth payMonth, LocalDate payDate,
      LocalDate periodFrom, LocalDate periodTo, String runType, String extraKind, String runName,
      List<Value> payments, List<Value> deductions, long totalPayment, long totalDeduction, long netPay,
      List<Method> calcMethods, Attendance attendance, String footer) {}

  record Issued(int issued, int skipped) {}
  record Send(List<Long> payslipIds, List<String> channels) {}
  record Sent(int sent, int failed, List<Object> failures) {}
  record Target(long id, long runId) {}
  record Stored(long id, String json, String status, OffsetDateTime sentAt, OffsetDateTime readAt) {}
  record Delivery(String channel, String status, String errorMessage, int attemptNo, OffsetDateTime sentAt) {}
  // Spring MVC는 DEBUG에서 응답 객체를 문자열로 기록하므로 명세서 본문과 금액을 제외한다.
  record Detail(long payslipId, @JsonUnwrapped Snapshot snapshot) {
    @Override public String toString() { return "Detail[payslipId=" + payslipId + "]"; }
  }

  record AdminDetail(long payslipId, @JsonUnwrapped Snapshot snapshot, String status,
      OffsetDateTime sentAt, OffsetDateTime readAt, List<Delivery> deliveries) {
    @Override public String toString() { return "AdminDetail[payslipId=" + payslipId + "]"; }
  }
  record AdminRow(long payslipId, String slipNo, long runId, long employeeId, String empNo, String employeeName,
      String departmentName, long totalNet, String status, OffsetDateTime sentAt, OffsetDateTime readAt, String lastError) {}
  record Page(List<AdminRow> content, int page, int size, long totalElements, long totalPages) {
    @Override public String toString() { return "Page[page=" + page + ", size=" + size + "]"; }
  }
  record Mine(long payslipId, String slipNo, YearMonth payMonth, String runType, String extraKind,
      LocalDate payDate, long totalNet, boolean isNew) {}
  record MyList(List<Mine> content) {
    @Override public String toString() { return "MyList[count=" + content.size() + "]"; }
  }
}


package com.goodlifecoder.groupware.report;

import com.goodlifecoder.groupware.report.ConfirmedPayroll.Totals;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/** 정산 스냅샷을 사용하는 조회 화면과 엑셀의 공통 응답 형태다. */
final class ReportData {
  private ReportData() {}

  record Element(long elementId, String name, String kind) {}
  record Line(long runId, YearMonth payMonth, String runType, String runName, long employeeId, String empNo,
      String employeeName, String departmentName, Map<Long, Long> amounts, long totalPayment, long totalDeduction,
      long totalNet) {}
  record Subtotal(String departmentName, long headcount, BigDecimal totalPayment, BigDecimal totalDeduction,
      BigDecimal totalNet) {}
  record Ledger(List<Element> elements, List<Line> rows, List<Subtotal> departmentSubtotals, Totals total) {
    @Override public String toString() { return "Ledger[rowCount=" + rows.size() + "]"; }
  }

  record ComparisonRow(long elementId, String name, String kind, BigDecimal base, BigDecimal compare,
      BigDecimal diff, BigDecimal changeRate) {}
  record ComparisonSummary(Totals base, Totals compare, BigDecimal diff, BigDecimal changeRate) {}
  record Comparison(YearMonth baseMonth, YearMonth compareMonth, List<ComparisonRow> rows, ComparisonSummary summary) {
    @Override public String toString() { return "Comparison[rowCount=" + rows.size() + "]"; }
  }

  record EmployeeYear(long employeeId, String empNo, String employeeName, String departmentName,
      Map<String, BigDecimal> monthlyNet, BigDecimal totalPayment, BigDecimal totalDeduction, BigDecimal totalNet) {}
  record Annual(List<EmployeeYear> rows, Totals total) {
    @Override public String toString() { return "Annual[rowCount=" + rows.size() + "]"; }
  }
}

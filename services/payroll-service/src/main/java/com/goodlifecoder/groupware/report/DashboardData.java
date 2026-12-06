
package com.goodlifecoder.groupware.report;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

/** 확정 금액 집계와 현재 운영 상태를 한 대시보드 응답으로 반환한다. */
final class DashboardData {
  private DashboardData() {}

  record CurrentRun(long runId, String status) {}
  record Kpi(BigDecimal totalLaborCost, Long headcount, BigDecimal averagePay, BigDecimal changeRate) {}
  record Trend(YearMonth month, BigDecimal totalLaborCost) {}
  record DepartmentCost(String departmentName, BigDecimal totalLaborCost, BigDecimal ratio) {}
  record OpenRun(long runId, YearMonth payMonth, String runType, String name, String status,
      long payslipNotSent, long payslipUnread) {}
  record Todo(Long unassigned, Long missingInfo, List<OpenRun> openRuns, List<String> warnings) {}
  record Dashboard(YearMonth month, CurrentRun currentRun, Kpi kpi, List<Trend> trend,
      List<DepartmentCost> byDepartment, Todo todo) {
    @Override public String toString() { return "Dashboard[month=" + month + "]"; }
  }
}

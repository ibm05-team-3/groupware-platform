
package com.goodlifecoder.groupware.report;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/** API 조건을 검증한 뒤 정산 SQL과 다운로드 감사 기록에 같은 조건을 전달한다. */
record ReportFilters(String runType, Long departmentId, Long employeeId) {
  ReportFilters {
    if (runType != null && !List.of("REGULAR", "EXTRA").contains(runType)) {
      throw ReportProblem.invalid("runType", "INVALID_VALUE");
    }
    if (departmentId != null && departmentId < 1) throw ReportProblem.invalid("departmentId", "INVALID_VALUE");
    if (employeeId != null && employeeId < 1) throw ReportProblem.invalid("employeeId", "INVALID_VALUE");
  }

  ConfirmedPayroll.Scope scope(UUID tenant, List<YearMonth> months) {
    return new ConfirmedPayroll.Scope(tenant, months, runType, departmentId, employeeId);
  }

  static YearMonth month(String value, String field) {
    if (value == null || value.isBlank()) throw ReportProblem.invalid(field, "REQUIRED");
    if (!value.matches("[0-9]{4}-(0[1-9]|1[0-2])")) throw ReportProblem.invalid(field, "INVALID_VALUE");
    try {
      return YearMonth.parse(value);
    } catch (DateTimeParseException failure) {
      throw ReportProblem.invalid(field, "INVALID_VALUE");
    }
  }

  record LedgerQuery(YearMonth fromMonth, YearMonth toMonth, ReportFilters filter) {
    LedgerQuery {
      long months = ChronoUnit.MONTHS.between(fromMonth, toMonth);
      if (months < 0 || months >= 12) throw ReportProblem.invalid("toMonth", "INVALID_RANGE");
    }

    ConfirmedPayroll.Scope scope(UUID tenant) {
      int months = (int) ChronoUnit.MONTHS.between(fromMonth, toMonth) + 1;
      return filter.scope(tenant, ConfirmedPayroll.Scope.months(fromMonth, months));
    }
  }
}

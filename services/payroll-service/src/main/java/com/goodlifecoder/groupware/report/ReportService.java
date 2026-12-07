
package com.goodlifecoder.groupware.report;

import static com.goodlifecoder.groupware.report.ReportData.*;

import com.goodlifecoder.groupware.common.PayrollChangeRate;
import com.goodlifecoder.groupware.report.ConfirmedPayroll.Scope;
import com.goodlifecoder.groupware.report.ConfirmedPayroll.Totals;
import com.goodlifecoder.groupware.report.ReportFilters.LedgerQuery;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Controller의 조건을 확정 집계 SQL에 넘겨 급여대장·비교·누계 화면의 응답을 만든다. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class ReportService {
  private static final int MAX_LEDGER_ROWS = 10_000;
  private final ReportRepository repository;
  private final ConfirmedPayroll confirmed;
  private final int maxLedgerRows;

  @Autowired
  ReportService(ReportRepository repository, ConfirmedPayroll confirmed) {
    this(repository, confirmed, MAX_LEDGER_ROWS);
  }

  ReportService(ReportRepository repository, ConfirmedPayroll confirmed, int maxLedgerRows) {
    this.repository = repository;
    this.confirmed = confirmed;
    this.maxLedgerRows = maxLedgerRows;
  }

  /** 화면과 엑셀의 공통 조회다. 한도를 넘으면 동적 열과 집계를 읽기 전에 400을 반환한다. */
  public Ledger ledger(UUID tenant, LedgerQuery query) {
    var scope = query.scope(tenant);
    var lines = repository.lines(scope, maxLedgerRows + 1);
    if (lines.size() > maxLedgerRows) throw ReportProblem.tooLarge();
    if (lines.isEmpty()) return new Ledger(List.of(), List.of(), List.of(), Totals.ZERO);

    repository.fillAmounts(scope, lines);
    var subtotals = confirmed.departments(scope).stream().map(department -> {
      var total = department.totals();
      return new Subtotal(department.departmentName(), total.headcount(), total.totalPayment(),
          total.totalDeduction(), total.totalNet());
    }).toList();
    return new Ledger(repository.elements(scope), List.copyOf(lines.values()), subtotals, repository.total(scope));
  }

  /** 비교월을 결정한 후 항목 합계와 줄의 실지급 합계를 서로 독립적으로 읽는다. */
  public Comparison compare(UUID tenant, YearMonth base, String compareTo, ReportFilters filters) {
    YearMonth other = switch (compareTo) {
      case "PREV_MONTH" -> base.minusMonths(1);
      case "PREV_YEAR" -> base.minusYears(1);
      default -> throw ReportProblem.invalid("compareTo", "INVALID_VALUE");
    };
    var scope = filters.scope(tenant, List.of(base, other));
    var months = confirmed.monthly(scope);
    var baseTotal = months.containsKey(base) ? months.get(base).totals() : Totals.ZERO;
    var otherTotal = months.containsKey(other) ? months.get(other).totals() : Totals.ZERO;
    var summary = new ComparisonSummary(baseTotal, otherTotal, baseTotal.totalNet().subtract(otherTotal.totalNet()),
        PayrollChangeRate.between(baseTotal.totalNet(), otherTotal.totalNet()));
    return new Comparison(base, other, repository.compare(scope, base, other), summary);
  }

  /** 연간 누계는 직원별 월 집계와 전체 줄 합계로 구성한다. */
  public Annual annual(UUID tenant, Integer year, ReportFilters filters) {
    if (year == null) throw ReportProblem.invalid("year", "REQUIRED");
    if (year < 1 || year > 9999) throw ReportProblem.invalid("year", "INVALID_VALUE");
    var scope = filters.scope(tenant, Scope.months(YearMonth.of(year, 1), 12));
    return new Annual(repository.annual(scope), repository.total(scope));
  }
}

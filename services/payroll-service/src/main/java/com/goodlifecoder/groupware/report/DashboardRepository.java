
package com.goodlifecoder.groupware.report;

import static com.goodlifecoder.groupware.report.DashboardData.*;

import com.goodlifecoder.groupware.report.ConfirmedPayroll.MonthTotals;
import com.goodlifecoder.groupware.report.ConfirmedPayroll.Scope;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 대시보드의 확정 집계와 최신 정산·명세서 상태를 같은 DB 스냅샷으로 읽는다. */
@Repository
class DashboardRepository {
  private final NamedParameterJdbcTemplate jdbc;
  private final ConfirmedPayroll confirmed;

  DashboardRepository(NamedParameterJdbcTemplate jdbc, ConfirmedPayroll confirmed) {
    this.jdbc = jdbc;
    this.confirmed = confirmed;
  }

  record Snapshot(CurrentRun currentRun, Map<YearMonth, MonthTotals> monthly,
      List<ConfirmedPayroll.Department> departments, List<OpenRun> openRuns) {}

  /** 금액은 공통 확정 조건을 적용하고, 진행 상태는 사용자가 지금 할 일이므로 확정 전도 읽는다. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Snapshot read(UUID tenant, YearMonth month, List<YearMonth> trendMonths) {
    var currentRun = jdbc.query("""
        SELECT id, status FROM payroll_runs WHERE tenant_id = :tenant AND pay_month = :month AND run_type = 'REGULAR'
        """, Map.of("tenant", tenant, "month", month.toString()),
        rs -> rs.next() ? new CurrentRun(rs.getLong("id"), rs.getString("status")) : null);
    var monthly = confirmed.monthly(new Scope(tenant, trendMonths, null, null, null));
    var departments = confirmed.departments(new Scope(tenant, List.of(month), null, null, null));
    return new Snapshot(currentRun, monthly, departments, openRuns(tenant));
  }

  /** 포함 줄과 발급된 명세서를 비교해, 공개나 발급이 필요한 수와 직원의 미열람 수를 센다. */
  private List<OpenRun> openRuns(UUID tenant) {
    return jdbc.query("""
        SELECT r.id, r.pay_month, r.run_type, r.name, r.status,
          CASE WHEN r.status = 'CONFIRMED' THEN
            count(l.id) FILTER (WHERE p.id IS NULL OR p.status IN ('NOT_SENT', 'FAILED'))
          ELSE count(l.id) END AS not_sent,
          count(p.id) FILTER (WHERE p.status = 'SENT') AS unread
        FROM payroll_runs r
        LEFT JOIN payroll_run_lines l ON l.tenant_id = r.tenant_id AND l.run_id = r.id AND l.included_yn = 'Y'
        LEFT JOIN payroll_payslips p ON p.tenant_id = l.tenant_id AND p.run_id = l.run_id AND p.line_id = l.id
        WHERE r.tenant_id = :tenant AND r.status <> 'SENT'
        GROUP BY r.id ORDER BY r.pay_month DESC, r.id DESC
        """, Map.of("tenant", tenant), (rs, index) -> new OpenRun(rs.getLong("id"), YearMonth.parse(rs.getString("pay_month")),
        rs.getString("run_type"), rs.getString("name"), rs.getString("status"), rs.getLong("not_sent"), rs.getLong("unread")));
  }
}

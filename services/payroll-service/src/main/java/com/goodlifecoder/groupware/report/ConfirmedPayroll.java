
package com.goodlifecoder.groupware.report;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 급여 조회와 대시보드의 확정 집계를 위한 SQL 경계다.
 * 재계산 중인 금액이 장부에 들어가는 것을 막고, 확정 당시의 부서와 금액만 사용한다.
 */
@Repository
class ConfirmedPayroll {
  static final String AMOUNTS = """
      coalesce(sum(l.total_payment), 0) AS payment,
      coalesce(sum(l.total_deduction), 0) AS deduction,
      coalesce(sum(l.total_net), 0) AS net
      """;
  private final NamedParameterJdbcTemplate jdbc;

  ConfirmedPayroll(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  record Scope(UUID tenant, List<YearMonth> months, String runType, Long departmentId, Long employeeId) {
    /** 조회 기간을 SQL의 월 집합으로 바꾼다. 월별 비교는 필요한 두 달만 넘긴다. */
    static List<YearMonth> months(YearMonth first, int count) {
      return IntStream.range(0, count).mapToObj(first::plusMonths).toList();
    }

    /** 월별 KPI의 확정 정산 존재 여부를 보존하도록 포함 줄을 LEFT JOIN할 수 있다. */
    String from(boolean keepEmptyRuns) {
      return """
          FROM payroll_runs r
          %s payroll_run_lines l ON l.tenant_id = r.tenant_id AND l.run_id = r.id AND l.included_yn = 'Y'
          """.formatted(keepEmptyRuns ? "LEFT JOIN" : "JOIN")
          + (departmentId == null ? "" : " AND l.department_id = :department ")
          + (employeeId == null ? "" : " AND l.employee_id = :employee ");
    }

    String where() {
      return " WHERE r.tenant_id = :tenant AND r.status IN ('CONFIRMED', 'SENT') AND r.pay_month IN (:months) "
          + (runType == null ? "" : " AND r.run_type = :type ");
    }

    MapSqlParameterSource parameters() {
      return new MapSqlParameterSource("tenant", tenant)
          .addValue("months", months.stream().map(YearMonth::toString).toList())
          .addValue("type", runType).addValue("department", departmentId).addValue("employee", employeeId);
    }
  }

  record Totals(long headcount, BigDecimal totalPayment, BigDecimal totalDeduction, BigDecimal totalNet) {
    static final Totals ZERO = new Totals(0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

    static Totals read(ResultSet rs) throws SQLException {
      return new Totals(rs.getLong("headcount"), rs.getBigDecimal("payment"),
          rs.getBigDecimal("deduction"), rs.getBigDecimal("net"));
    }
  }

  record MonthTotals(YearMonth month, Totals totals, long distinctEmployees) {}
  record Department(String departmentName, Totals totals) {}

  /** 여러 정산에 같은 직원이 있어도 대시보드 인원은 한 번만 센다. 장부 인원은 포함 줄 수다. */
  Map<YearMonth, MonthTotals> monthly(Scope scope) {
    return jdbc.query("""
        SELECT r.pay_month, count(l.id) AS headcount, count(DISTINCT l.employee_id) AS employees,
        """ + AMOUNTS + scope.from(true) + scope.where() + " GROUP BY r.pay_month",
        scope.parameters(), (rs, index) -> new MonthTotals(YearMonth.parse(rs.getString("pay_month")), Totals.read(rs),
            rs.getLong("employees"))).stream().collect(Collectors.toMap(MonthTotals::month, row -> row));
  }

  /** 정산에 저장된 부서 ID로 소계하고, 부서명이 바뀌었다면 결과의 마지막 스냅샷으로 표시한다. */
  List<Department> departments(Scope scope) {
    return jdbc.query("""
        WITH lines AS (
          SELECT l.department_id, l.department_name, l.total_payment, l.total_deduction, l.total_net,
                 r.pay_month, r.id AS run_id, l.id
        """ + scope.from(false) + scope.where() + """
        ), totals AS (
          SELECT l.department_id, count(*) AS headcount,
        """ + AMOUNTS + """
          FROM lines l GROUP BY l.department_id
        ), names AS (
          SELECT DISTINCT ON (department_id) department_id, department_name FROM lines
          ORDER BY department_id, pay_month DESC, run_id DESC, id DESC
        )
        SELECT coalesce(CASE WHEN t.department_id IS NOT NULL THEN n.department_name END, '(부서 없음)') AS name,
               t.headcount, t.payment, t.deduction, t.net
        FROM totals t JOIN names n ON t.department_id IS NOT DISTINCT FROM n.department_id
        ORDER BY t.department_id IS NULL, name, t.department_id
        """, scope.parameters(), (rs, index) -> new Department(rs.getString("name"), Totals.read(rs)));
  }
}

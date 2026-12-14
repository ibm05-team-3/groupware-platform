
package com.goodlifecoder.groupware.report;

import static com.goodlifecoder.groupware.report.ConfirmedPayroll.AMOUNTS;
import static com.goodlifecoder.groupware.report.ReportData.*;

import com.goodlifecoder.groupware.common.PayrollChangeRate;
import com.goodlifecoder.groupware.report.ConfirmedPayroll.Scope;
import com.goodlifecoder.groupware.report.ConfirmedPayroll.Totals;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 조회 서비스가 확정 스냅샷에서 장부와 집계를 읽고 엑셀 제공 시 감사 이력 한 줄을 쓴다. */
@Repository
class ReportRepository {
  private final NamedParameterJdbcTemplate jdbc;

  ReportRepository(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** 한도를 넘긴 요청은 항목을 읽기 전에 거절한다. 정렬의 마지막 키로 줄 ID를 사용한다. */
  LinkedHashMap<Long, Line> lines(Scope scope, int limit) {
    return jdbc.query("""
        SELECT l.id, r.id AS run_id, r.pay_month, r.run_type, r.name AS run_name,
               l.employee_id, l.emp_no, l.employee_name, l.department_name, l.total_payment, l.total_deduction, l.total_net
        """ + scope.from(false) + scope.where() + " ORDER BY r.pay_month, r.id, l.emp_no, l.id LIMIT :limit",
        scope.parameters().addValue("limit", limit), rs -> {
          var rows = new LinkedHashMap<Long, Line>();
          while (rs.next()) {
            rows.put(rs.getLong("id"), new Line(rs.getLong("run_id"), YearMonth.parse(rs.getString("pay_month")),
                rs.getString("run_type"), rs.getString("run_name"), rs.getLong("employee_id"), rs.getString("emp_no"),
                rs.getString("employee_name"), rs.getString("department_name"), new LinkedHashMap<>(),
                rs.getLong("total_payment"), rs.getLong("total_deduction"), rs.getLong("total_net")));
          }
          return rows;
        });
  }

  /** 장부의 동적 열은 가장 최근 항목 스냅샷의 이름·종류·순서를 사용한다. */
  List<Element> elements(Scope scope) {
    return jdbc.query("""
        WITH items AS (
          SELECT i.element_id, i.element_name, i.kind, i.sort_order, r.pay_month, r.id AS run_id, l.id AS line_id
        """ + itemSource(scope) + """
        ), latest AS (
          SELECT DISTINCT ON (element_id) element_id, element_name, kind, sort_order FROM items
          ORDER BY element_id, pay_month DESC, run_id DESC, line_id DESC
        )
        SELECT * FROM latest ORDER BY kind DESC, sort_order, element_id
        """, scope.parameters(), (rs, index) ->
        new Element(rs.getLong("element_id"), rs.getString("element_name"), rs.getString("kind")));
  }

  /** 정산 때 수기로 바뀐 최종 셀 값을 포함 줄 응답에 연결한다. */
  void fillAmounts(Scope scope, LinkedHashMap<Long, Line> rows) {
    jdbc.query("SELECT i.line_id, i.element_id, i.amount " + itemSource(scope),
        scope.parameters(), (RowCallbackHandler) rs -> rows.get(rs.getLong("line_id")).amounts()
            .put(rs.getLong("element_id"), rs.getLong("amount")));
  }

  /** 총액은 정산 줄에서 계산한다. 지급 항목이 없는 줄도 인원과 합계에 들어간다. */
  Totals total(Scope scope) {
    return jdbc.queryForObject("SELECT count(*) AS headcount, " + AMOUNTS + scope.from(false) + scope.where(),
        scope.parameters(), (rs, index) -> Totals.read(rs));
  }

  /** 두 달의 최종 항목 금액만 SQL로 더해 한쪽에만 있는 항목도 비교할 수 있게 한다. */
  List<ComparisonRow> compare(Scope scope, YearMonth baseMonth, YearMonth compareMonth) {
    return jdbc.query("""
        WITH amounts AS (
          SELECT i.element_id, i.element_name, i.kind, i.sort_order, r.pay_month, r.id AS run_id, l.id AS line_id,
                 coalesce(sum(i.amount) FILTER (WHERE r.pay_month = :base) OVER (PARTITION BY i.element_id), 0) AS base,
                 coalesce(sum(i.amount) FILTER (WHERE r.pay_month = :other) OVER (PARTITION BY i.element_id), 0) AS other
        """ + itemSource(scope) + """
        ), latest AS (
          SELECT DISTINCT ON (element_id) * FROM amounts
          ORDER BY element_id, pay_month DESC, run_id DESC, line_id DESC
        )
        SELECT * FROM latest ORDER BY kind DESC, sort_order, element_id
        """, scope.parameters().addValue("base", baseMonth.toString()).addValue("other", compareMonth.toString()),
        (rs, index) -> {
          BigDecimal base = rs.getBigDecimal("base");
          BigDecimal other = rs.getBigDecimal("other");
          return new ComparisonRow(rs.getLong("element_id"), rs.getString("element_name"), rs.getString("kind"),
              base, other, base.subtract(other), PayrollChangeRate.between(base, other));
        });
  }

  /** 사번과 부서가 바뀌어도 직원 ID는 유지한다. SQL이 월별 실지급과 직원별 연간 합계를 만든다. */
  List<EmployeeYear> annual(Scope scope) {
    return jdbc.query("""
        WITH lines AS (
          SELECT l.id, r.id AS run_id, r.pay_month, l.employee_id, l.emp_no, l.employee_name, l.department_name,
                 l.total_payment, l.total_deduction, l.total_net
        """ + scope.from(false) + scope.where() + """
        ), employees AS (
          SELECT DISTINCT ON (employee_id) employee_id, emp_no, employee_name, department_name FROM lines
          ORDER BY employee_id, pay_month DESC, run_id DESC, id DESC
        ), monthly AS (
          SELECT l.employee_id, l.pay_month,
        """ + AMOUNTS + """
          FROM lines l GROUP BY l.employee_id, l.pay_month
        ), totals AS (
          SELECT employee_id, pay_month, net,
                 sum(payment) OVER (PARTITION BY employee_id) AS total_payment,
                 sum(deduction) OVER (PARTITION BY employee_id) AS total_deduction,
                 sum(net) OVER (PARTITION BY employee_id) AS total_net
          FROM monthly
        )
        SELECT e.*, t.pay_month, t.net, t.total_payment, t.total_deduction, t.total_net
        FROM employees e JOIN totals t USING (employee_id) ORDER BY e.emp_no, e.employee_id, t.pay_month
        """, scope.parameters(), rs -> {
          var employees = new LinkedHashMap<Long, EmployeeYear>();
          while (rs.next()) {
            long id = rs.getLong("employee_id");
            var employee = employees.get(id);
            if (employee == null) {
              employee = new EmployeeYear(id, rs.getString("emp_no"), rs.getString("employee_name"),
                  rs.getString("department_name"), new LinkedHashMap<>(), rs.getBigDecimal("total_payment"),
                  rs.getBigDecimal("total_deduction"), rs.getBigDecimal("total_net"));
              employees.put(id, employee);
            }
            employee.monthlyNet().put(rs.getString("pay_month"), rs.getBigDecimal("net"));
          }
          return List.copyOf(employees.values());
        });
  }

  /** 파일 응답에 앞서 토큰 회사의 다운로드 이력에 조회 조건과 회원 ID를 기록한다. */
  void recordExport(UUID tenant, UUID actor, String conditions) {
    jdbc.update("""
        INSERT INTO payroll_export_logs(tenant_id, export_type, conditions, exported_by)
        VALUES (:tenant, 'PAYROLL_LEDGER', CAST(:conditions AS jsonb), :actor)
        """, new MapSqlParameterSource("tenant", tenant).addValue("conditions", conditions).addValue("actor", actor));
  }

  private String itemSource(Scope scope) {
    return scope.from(false) + " JOIN payroll_run_line_items i ON i.tenant_id = l.tenant_id AND i.line_id = l.id "
        + scope.where();
  }
}

package com.goodlifecoder.groupware.payslip;

import static com.goodlifecoder.groupware.payslip.PayslipData.*;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 토큰 회사의 확정 줄에서 명세서 원본을 읽고 발급 JSON·공개 상태·교부 기록을 저장한다. */
@Repository
class PayslipRepository {
  private final NamedParameterJdbcTemplate jdbc;

  PayslipRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

  /** GP-37의 정산 수정과 같은 행을 잠근다. 여러 정산을 발송할 때는 호출자가 ID 순으로 잠근다. */
  Run lockRun(UUID tenant, long run) {
    Run result = jdbc.query("""
        SELECT * FROM payroll_runs WHERE tenant_id = :tenant AND id = :id FOR UPDATE
        """, id(tenant, run), rs -> rs.next() ? new Run(rs.getLong("id"), rs.getString("status"),
        rs.getString("run_type"), rs.getString("extra_kind"), rs.getString("name"), YearMonth.parse(rs.getString("pay_month")),
        rs.getObject("pay_date", LocalDate.class), rs.getObject("period_from", LocalDate.class),
        rs.getObject("period_to", LocalDate.class), rs.getInt("version")) : null);
    if (result == null) throw PayslipProblem.notFound();
    return result;
  }

  /** 확정 포함 줄과 해당 줄의 체계 문구를 읽는다. 기존 명세서는 발급 후보에서 구분한다. */
  List<Source> sources(UUID tenant, long run) {
    return jdbc.query("""
        SELECT l.*, s.payslip_footer, p.id IS NOT NULL AS issued
        FROM payroll_run_lines l
        JOIN payroll_runs r ON r.tenant_id = l.tenant_id AND r.id = l.run_id
        LEFT JOIN payroll_assignments a ON a.tenant_id = l.tenant_id AND a.id = l.assignment_id
        LEFT JOIN payroll_structures s ON s.tenant_id = l.tenant_id AND s.id = coalesce(a.structure_id, r.structure_id)
        LEFT JOIN payroll_payslips p ON p.tenant_id = l.tenant_id AND p.line_id = l.id
        WHERE l.tenant_id = :tenant AND l.run_id = :id AND l.included_yn = 'Y'
        ORDER BY l.id
        """, id(tenant, run), (rs, n) -> new Source(rs.getLong("id"), rs.getLong("employee_id"),
        new Employee(rs.getString("emp_no"), rs.getString("employee_name"), rs.getString("department_name"),
            rs.getString("grade_name"), rs.getString("position_name")),
        new Attendance(rs.getBigDecimal("work_days"), rs.getBigDecimal("work_hours"), rs.getBigDecimal("overtime_hours"),
            rs.getBigDecimal("night_hours"), rs.getBigDecimal("holiday_hours")),
        won(rs, "total_payment"), won(rs, "total_deduction"), won(rs, "total_net"),
        rs.getString("payslip_footer"), rs.getBoolean("issued")));
  }

  /** 정산에 고정한 항목 이름과 최종 금액을 읽고 계산 방식·보조 설명을 발급에만 사용한다. */
  Map<Long, List<LineItem>> items(UUID tenant, long run) {
    return jdbc.query("""
        SELECT i.line_id, i.element_name, i.kind, i.amount, i.calc_detail, e.calc_type, e.formula_text
        FROM payroll_run_line_items i
        JOIN payroll_run_lines l ON l.tenant_id = i.tenant_id AND l.id = i.line_id
        JOIN payroll_elements e ON e.tenant_id = i.tenant_id AND e.id = i.element_id
        WHERE l.tenant_id = :tenant AND l.run_id = :id AND l.included_yn = 'Y'
        ORDER BY i.line_id, i.sort_order, i.id
        """, id(tenant, run), rs -> {
          var rows = new HashMap<Long, List<LineItem>>();
          while (rs.next()) {
            var item = new LineItem(rs.getLong("line_id"), rs.getString("element_name"), rs.getString("kind"),
                rs.getLong("amount"), rs.getString("calc_type"), rs.getString("calc_detail"), rs.getString("formula_text"));
            rows.computeIfAbsent(item.lineId(), ignored -> new ArrayList<>()).add(item);
          }
          return rows;
        });
  }

  /** 잠근 정산의 회사·귀속월·종류 안에서 가장 큰 발급번호를 읽는다. */
  int lastNumber(UUID tenant, String prefix) {
    // 같은 달의 여러 추가 정산이 동시에 발급되어도 번호 순번을 공유한다.
    jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))",
        Map.of("key", "payroll-slip-number:" + tenant + ":" + prefix), rs -> {});
    return jdbc.queryForObject("""
        SELECT coalesce(max(CAST(right(slip_no, 6) AS integer)), 0) FROM payroll_payslips
        WHERE tenant_id = :tenant AND slip_no ~ :pattern
        """, Map.of("tenant", tenant, "pattern", "^" + prefix + "[0-9]{6}$"), Integer.class);
  }

  /** 발급 시 한 번만 JSONB를 삽입한다. 이후 발송·열람 SQL은 snapshot에 쓰지 않는다. */
  void insert(UUID tenant, long run, Source line, String number, String snapshot) {
    jdbc.update("""
        INSERT INTO payroll_payslips(tenant_id, slip_no, run_id, line_id, employee_id, snapshot)
        VALUES (:tenant, :number, :id, :line, :employee, cast(:snapshot AS jsonb))
        """, id(tenant, run).addValue("line", line.id()).addValue("employee", line.employeeId())
        .addValue("number", number).addValue("snapshot", snapshot));
  }

  /** 검색·정렬과 금액 표시는 발급 JSON을 기준으로 한다. 부서 ID 필터만 확정 줄을 참조한다. */
  Page list(UUID tenant, YearMonth month, String type, Long department, String status, String q, int page, int size) {
    var where = new StringBuilder("""
        FROM payroll_payslips p
        JOIN payroll_run_lines l ON l.tenant_id = p.tenant_id AND l.id = p.line_id
        WHERE p.tenant_id = :tenant
        """);
    if (month != null) where.append(" AND p.snapshot->>'payMonth' = :month");
    if (type != null) where.append(" AND p.snapshot->>'runType' = :type");
    if (department != null) where.append(" AND l.department_id = :department");
    if (status != null) where.append(" AND p.status = :status");
    if (q != null) where.append(" ").append("""
        AND (strpos(lower(p.snapshot #>> '{employee,empNo}'), lower(:q)) > 0
          OR strpos(lower(p.snapshot #>> '{employee,name}'), lower(:q)) > 0)
        """);
    var params = new MapSqlParameterSource("tenant", tenant).addValue("month", month == null ? null : month.toString())
        .addValue("type", type).addValue("department", department).addValue("status", status).addValue("q", q)
        .addValue("size", size).addValue("offset", (long) page * size);
    long total = jdbc.queryForObject("SELECT count(*) " + where, params, Long.class);
    var rows = jdbc.query("""
        SELECT p.id, p.slip_no, p.run_id, p.employee_id, p.status, p.sent_at, p.read_at,
               p.snapshot #>> '{employee,empNo}' AS emp_no, p.snapshot #>> '{employee,name}' AS name,
               p.snapshot #>> '{employee,departmentName}' AS department,
               CAST(p.snapshot->>'netPay' AS bigint) AS total_net,
               (SELECT CASE WHEN d.status = 'FAILED' THEN d.error_message END
                FROM payroll_payslip_deliveries d
                WHERE d.tenant_id = p.tenant_id AND d.payslip_id = p.id
                ORDER BY d.sent_at DESC, d.id DESC LIMIT 1) AS last_error
        """ + where + " ORDER BY p.snapshot->>'payMonth' DESC, emp_no, p.id LIMIT :size OFFSET :offset",
        params, (rs, n) -> new AdminRow(rs.getLong("id"), rs.getString("slip_no"), rs.getLong("run_id"),
        rs.getLong("employee_id"), rs.getString("emp_no"), rs.getString("name"), rs.getString("department"),
        rs.getLong("total_net"), rs.getString("status"), time(rs, "sent_at"), time(rs, "read_at"), rs.getString("last_error")));
    return new Page(rows, page, size, total, (total + size - 1) / size);
  }

  /** 관리자 조회는 발급 JSON과 공개 상태만 읽고 교부 시각을 변경하지 않는다. */
  Stored admin(UUID tenant, long slip) {
    return find("SELECT * FROM payroll_payslips WHERE tenant_id = :tenant AND id = :id", id(tenant, slip));
  }

  /** 같은 회사 명세서의 발송 시도 순서와 실패 메시지를 조회한다. */
  List<Delivery> deliveries(UUID tenant, long slip) {
    return jdbc.query("""
        SELECT * FROM payroll_payslip_deliveries WHERE tenant_id = :tenant AND payslip_id = :id
        ORDER BY attempt_no, id
        """, id(tenant, slip), (rs, n) -> new Delivery(rs.getString("channel"), rs.getString("status"),
        rs.getString("error_message"), rs.getInt("attempt_no"), time(rs, "sent_at")));
  }

  /** 저장 전에 요청 ID 중 토큰 회사에 속한 것과 각각의 정산을 찾는다. */
  List<Target> targets(UUID tenant, List<Long> ids) {
    return jdbc.query("""
        SELECT id, run_id FROM payroll_payslips WHERE tenant_id = :tenant AND id IN (:ids) ORDER BY id
        """, Map.of("tenant", tenant, "ids", ids), (rs, n) -> new Target(rs.getLong("id"), rs.getLong("run_id")));
  }

  /** 정산 잠금 아래 명세서 행을 수정한다. 열람됐으면 상태와 최초 공개 시각을 유지한다. */
  void send(UUID tenant, long slip, UUID actor) {
    var params = id(tenant, slip).addValue("actor", actor);
    int applied = jdbc.update("""
        UPDATE payroll_payslips SET
          status = CASE WHEN status = 'READ' THEN status ELSE 'SENT' END,
          sent_at = CASE WHEN status = 'READ' THEN sent_at ELSE now() END, updated_at = now()
        WHERE tenant_id = :tenant AND id = :id
        """, params);
    if (applied != 1) throw PayslipProblem.notFound();
    // 앱 공개와 같은 트랜잭션에서 교부 이력을 쓴다. 명세서 행 잠금이 재발송 시도를 직렬화한다.
    int logged = jdbc.update("""
        INSERT INTO payroll_payslip_deliveries(tenant_id, payslip_id, channel, status, attempt_no, sent_by)
        SELECT :tenant, :id, 'APP', 'SENT', count(*) + 1, CAST(:actor AS uuid)
        FROM payroll_payslip_deliveries WHERE tenant_id = :tenant AND payslip_id = :id
        HAVING count(*) < 32767
        """, params);
    if (logged != 1) throw new PayslipProblem(org.springframework.http.HttpStatus.CONFLICT,
        "DELIVERY_ATTEMPT_LIMIT", "명세서의 발송 시도 기록 한도에 도달했습니다.");
  }

  /** 포함 줄 중 발급되지 않았거나 공개되지 않은 줄이 하나도 없을 때만 정산을 SENT로 전이한다. */
  void markRunSent(UUID tenant, Run run) {
    jdbc.update("""
        UPDATE payroll_runs r SET status = 'SENT', updated_at = now(), version = version + 1
        WHERE r.tenant_id = :tenant AND r.id = :id AND r.status = 'CONFIRMED' AND r.version = :version
          AND NOT EXISTS (
            SELECT 1 FROM payroll_run_lines l
            LEFT JOIN payroll_payslips p ON p.tenant_id = l.tenant_id AND p.line_id = l.id AND p.run_id = l.run_id
            WHERE l.tenant_id = :tenant AND l.run_id = :id AND l.included_yn = 'Y'
              AND (p.id IS NULL OR p.status NOT IN ('SENT', 'READ'))
          )
        """, id(tenant, run.id()).addValue("version", run.version()));
  }

  /** HR이 확인한 직원 ID의 공개된 명세서만, 귀속월 역순으로 반환한다. */
  MyList mine(UUID tenant, long employee, Integer year) {
    String sql = """
        SELECT id, slip_no, snapshot->>'payMonth' AS month, snapshot->>'runType' AS type,
               snapshot->>'extraKind' AS extra_kind, CAST(snapshot->>'payDate' AS date) AS pay_date,
               CAST(snapshot->>'netPay' AS bigint) AS total_net, read_at IS NULL AS is_new
        FROM payroll_payslips WHERE tenant_id = :tenant AND employee_id = :employee AND status IN ('SENT', 'READ')
        """;
    if (year != null) sql += " AND left(snapshot->>'payMonth', 4) = :year";
    var params = new MapSqlParameterSource("tenant", tenant).addValue("employee", employee)
        .addValue("year", year == null ? null : String.format(java.util.Locale.ROOT, "%04d", year));
    return new MyList(jdbc.query(sql + " ORDER BY month DESC, id DESC", params, (rs, n) ->
        new Mine(rs.getLong("id"), rs.getString("slip_no"), YearMonth.parse(rs.getString("month")),
            rs.getString("type"), rs.getString("extra_kind"), rs.getObject("pay_date", LocalDate.class),
            rs.getLong("total_net"), rs.getBoolean("is_new"))));
  }

  /** 직원의 첫 열람만 조건부 갱신한다. 동시에 열어도 첫 시각이 기록으로 남고, 본문은 발급 JSON이다. */
  Stored open(UUID tenant, long employee, long slip) {
    var params = id(tenant, slip).addValue("employee", employee);
    String visible = " WHERE tenant_id = :tenant AND employee_id = :employee AND id = :id AND status IN ('SENT', 'READ')";
    jdbc.update("UPDATE payroll_payslips SET read_at = now(), status = 'READ', updated_at = now()"
        + visible + " AND read_at IS NULL", params);
    return find("SELECT * FROM payroll_payslips" + visible, params);
  }

  private Stored find(String sql, MapSqlParameterSource params) {
    var result = jdbc.query(sql, params, rs -> rs.next() ? new Stored(rs.getLong("id"), rs.getString("snapshot"),
        rs.getString("status"), time(rs, "sent_at"), time(rs, "read_at")) : null);
    if (result == null) throw PayslipProblem.notFound();
    return result;
  }

  private Long won(ResultSet rs, String column) throws SQLException {
    var value = rs.getBigDecimal(column);
    return value == null ? null : value.longValueExact();
  }

  private OffsetDateTime time(ResultSet rs, String column) throws SQLException {
    return rs.getObject(column, OffsetDateTime.class);
  }

  private MapSqlParameterSource id(UUID tenant, long id) {
    return new MapSqlParameterSource("tenant", tenant).addValue("id", id);
  }
}

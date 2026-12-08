package com.goodlifecoder.groupware.run;

import static com.goodlifecoder.groupware.run.RunData.*;

import java.math.BigDecimal;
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
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

/** 정산과 직원·항목 스냅샷을 토큰 회사에서만 읽고, 잠근 정산 아래에서 ID·버전으로 변경한다. */
@Repository
class RunRepository {
  private final NamedParameterJdbcTemplate jdbc;

  RunRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

  /** 귀속월 내림차순의 한 페이지와 전체 수를 읽는다. */
  Page list(UUID tenant, Integer year, String type, String status, int page, int size) {
    String where = " WHERE tenant_id = :tenant";
    var p = new MapSqlParameterSource("tenant", tenant).addValue("type", type).addValue("status", status);
    if (year != null) {
      where += " AND pay_month BETWEEN :first AND :last";
      p.addValue("first", YearMonth.of(year, 1).toString()).addValue("last", YearMonth.of(year, 12).toString());
    }
    if (type != null) where += " AND run_type = :type";
    if (status != null) where += " AND status = :status";
    long total = jdbc.queryForObject("SELECT count(*) FROM payroll_runs" + where, p, Long.class);
    var rows = jdbc.query("SELECT * FROM payroll_runs" + where
        + " ORDER BY pay_month DESC, id DESC LIMIT :size OFFSET :offset",
        p.addValue("size", size).addValue("offset", (long) page * size), (rs, n) -> {
          var row = run(rs);
          return new ListEntry(row.id(), row.runType(), row.extraKind(), row.name(), row.month(), row.payDate(),
              row.headcount(), row.payment(), row.deduction(), row.net(), row.status(), row.confirmedAt());
        });
    return new Page(rows, page, size, total, (total + size - 1) / size);
  }

  /** 변경은 정산 마스터 행을 먼저 잠근다. 다른 회사 행과 없는 행은 같은 404다. */
  Run find(UUID tenant, long id, boolean lock) {
    var result = jdbc.query("SELECT * FROM payroll_runs WHERE tenant_id = :tenant AND id = :run"
        + (lock ? " FOR UPDATE" : ""), params(tenant, id), rs -> rs.next() ? run(rs) : null);
    if (result == null) throw RunProblem.notFound();
    return result;
  }

  /** 생성 요청과 회사 체계의 지급 규칙으로 초기 TARGET 정산을 만든다. */
  long insert(UUID tenant, String name, YearMonth month, Dates dates, Long structure, UUID actor,
      RunTypePolicy policy, String extraKind) {
    return jdbc.queryForObject("""
        INSERT INTO payroll_runs(tenant_id, name, pay_month, pay_date, period_from, period_to, structure_id, created_by,
          run_type, extra_kind)
        VALUES (:tenant, :name, :month, :date, :from, :to, :structure, :actor, :type, :kind) RETURNING id
        """, new MapSqlParameterSource("tenant", tenant).addValue("name", name).addValue("month", month.toString())
        .addValue("date", dates.payDate()).addValue("from", dates.from()).addValue("to", dates.to())
        .addValue("structure", structure).addValue("actor", actor).addValue("type", policy.name())
        .addValue("kind", extraKind), Long.class);
  }

  /** 월별 이름 할당을 같은 회사의 동시 EXTRA 생성끼리 직렬화한다. */
  List<String> lockExtraNames(UUID tenant, YearMonth month) {
    jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))",
        Map.of("key", "payroll-extra-name:" + tenant + ":" + month), rs -> {});
    return jdbc.queryForList("SELECT name FROM payroll_runs WHERE tenant_id = :tenant AND pay_month = :month",
        Map.of("tenant", tenant, "month", month.toString()), String.class);
  }

  /** 선택 지급 항목 및 시스템 공제의 테넌트·활성 상태를 확인하고 초기 저장이 끝날 때까지 보호한다. */
  List<Element> extraElements(UUID tenant, List<Long> ids, List<String> codes) {
    return jdbc.query("""
        SELECT * FROM payroll_elements WHERE tenant_id = :tenant AND use_yn = 'Y'
          AND (id IN (:ids) OR (system_yn = 'Y' AND kind = 'DEDUCTION' AND code IN (:codes)))
        ORDER BY sort_order, id FOR SHARE
        """, Map.of("tenant", tenant, "ids", ids, "codes", codes), (rs, n) -> new Element(
        rs.getLong("id"), rs.getString("code"), rs.getString("name"), rs.getString("kind"),
        yes(rs, "taxable_yn"), yes(rs, "system_yn"), won(rs, "nontax_limit"), null, null, null, null,
        rs.getInt("sort_order")));
  }

  /** 활성 체계의 지급일과 정산 시작일을 읽고 생성 중 정책이 바뀌지 않도록 필요 시 잠근다. */
  Structure structure(UUID tenant, long id, boolean lock, boolean activeOnly) {
    return jdbc.query("""
        SELECT id, pay_day_rule, period_start_day FROM payroll_structures
        WHERE tenant_id = :tenant AND id = :structure
        """ + (activeOnly ? " AND use_yn = 'Y'" : "") + (lock ? " FOR SHARE" : ""),
        Map.of("tenant", tenant, "structure", id),
        rs -> rs.next() ? new Structure(rs.getLong("id"), rs.getString("pay_day_rule"),
            rs.getInt("period_start_day")) : null);
  }

  /** 이미 만든 정기 정산이면 HR을 다시 호출하기 전에 충돌을 알린다. */
  boolean regularExists(UUID tenant, YearMonth month) {
    return jdbc.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM payroll_runs WHERE tenant_id = :tenant
          AND pay_month = :month AND run_type = 'REGULAR')
        """, Map.of("tenant", tenant, "month", month.toString()), Boolean.class);
  }

  /** 양 끝 HR 직원 중 정산 기간에 겹치는 배정을, 최신 시작일 우선으로 전달한다. */
  Map<Long, List<AssignmentRef>> assignments(UUID tenant, List<Long> employees, LocalDate from, LocalDate to) {
    if (employees.isEmpty()) return Map.of();
    return jdbc.query("""
        SELECT id, employee_id, structure_id FROM payroll_assignments
        WHERE tenant_id = :tenant AND employee_id = ANY(:employees)
          AND start_date <= :to AND (end_date IS NULL OR end_date >= :from)
        ORDER BY employee_id, start_date DESC, id DESC
        """, new MapSqlParameterSource("tenant", tenant).addValue("employees", new SqlArrayValue("bigint", employees.toArray()))
        .addValue("from", from).addValue("to", to), rs -> {
          var result = new HashMap<Long, List<AssignmentRef>>();
          while (rs.next()) result.computeIfAbsent(rs.getLong("employee_id"), ignored -> new ArrayList<>())
              .add(new AssignmentRef(rs.getLong("id"), rs.getLong("structure_id")));
          return result;
        });
  }

  /** 정산 그리드와 계산에 사용할 동일 회사 줄을 사번 순으로 읽는다. */
  List<Line> lines(UUID tenant, long run) {
    return jdbc.query("""
        SELECT * FROM payroll_run_lines WHERE tenant_id = :tenant AND run_id = :run ORDER BY emp_no, id
        """, params(tenant, run), (rs, n) -> new Line(rs.getLong("id"), rs.getLong("employee_id"),
        rs.getObject("assignment_id", Long.class), new Person(rs.getString("emp_no"), rs.getString("employee_name"),
        rs.getObject("department_id", Long.class), rs.getString("department_name"), rs.getString("grade_name"),
        rs.getString("position_name")), yes(rs, "included_yn"), rs.getString("exclude_reason"),
        new Attendance(rs.getBigDecimal("work_days"), rs.getBigDecimal("work_hours"), rs.getBigDecimal("overtime_hours"),
            rs.getBigDecimal("night_hours"), rs.getBigDecimal("holiday_hours")), yes(rs, "attendance_missing_yn"),
        rs.getLong("total_payment"), rs.getLong("total_deduction"), rs.getLong("total_net"),
        rs.getBigDecimal("change_rate"), rs.getInt("version")));
  }

  /** 대상 직원의 배정과 HR 정보에서 초기 줄을 만든다. */
  void insertLine(UUID tenant, Run run, long employee, Long assignment, Person person, boolean included, String reason) {
    jdbc.update("""
        INSERT INTO payroll_run_lines(tenant_id, run_id, employee_id, assignment_id, emp_no, employee_name,
          department_id, department_name, grade_name, position_name, included_yn, exclude_reason, attendance_missing_yn)
        VALUES (:tenant, :run, :employee, :assignment, :empNo, :name,
          :depId, :depName, :grade, :position, :included, :reason, :missing)
        """, personParams(params(tenant, run.id()), person).addValue("employee", employee).addValue("assignment", assignment)
        .addValue("included", yn(included)).addValue("reason", reason)
        .addValue("missing", yn(!run.policy().extra() && included)));
  }

  /** 재조회·확정의 HR 스냅샷과 배정을 갱신한다. 기존 포함 값은 호출자가 결정한다. */
  void updatePerson(UUID tenant, Run run, Line line, Long assignment, Person person, boolean included, String reason) {
    updateLine("""
        assignment_id = :assignment, emp_no = :empNo, employee_name = :name, department_id = :depId,
        department_name = :depName, grade_name = :grade, position_name = :position, included_yn = :included,
        exclude_reason = :reason, attendance_missing_yn = :missing
        """, personParams(lineParams(tenant, run.id(), line), person).addValue("assignment", assignment)
        .addValue("included", yn(included)).addValue("reason", reason)
        .addValue("missing", yn(!run.policy().extra() && included && line.attendance().missing())));
  }

  /** 대상 확인 단계의 포함과 제외 사유를 저장한다. */
  void updateTarget(UUID tenant, Run run, Line line, boolean included, String reason) {
    updateLine("included_yn = :included, exclude_reason = :reason, attendance_missing_yn = :missing",
        lineParams(tenant, run.id(), line).addValue("included", yn(included)).addValue("reason", reason)
        .addValue("missing", yn(!run.policy().extra() && included && line.attendance().missing())));
  }

  /** 직접 입력·엑셀·근태 가져오기가 공유한다. 누락 판정과 줄 버전을 근태 값과 함께 저장한다. */
  void updateAttendance(UUID tenant, long run, Line line, Attendance a) {
    updateLine("""
        work_days = :days, work_hours = :hours, overtime_hours = :ot, night_hours = :night,
        holiday_hours = :holiday, attendance_missing_yn = :missing
        """, lineParams(tenant, run, line).addValue("days", a.workDays()).addValue("hours", a.workHours())
        .addValue("ot", a.overtimeHours()).addValue("night", a.nightHours()).addValue("holiday", a.holidayHours())
        .addValue("missing", yn(line.included() && a.missing())));
  }

  /** 최종 금액과 직전 월 변동률을 해당 버전의 줄에 기록한다. */
  void updateAmounts(UUID tenant, Run run, Line line, long payment, long deduction, BigDecimal change) {
    updateLine("""
        total_payment = :pay, total_deduction = :deduction, total_net = :net, change_rate = :change,
        attendance_missing_yn = :missing
        """, lineParams(tenant, run.id(), line).addValue("pay", payment).addValue("deduction", deduction)
        .addValue("net", payment - deduction).addValue("change", change)
        .addValue("missing", yn(!run.policy().extra() && line.included() && line.attendance().missing())));
  }

  /** 부모를 잠근 상태에서 대상이 아니게 된 줄을 버전에 맞춰 지운다. */
  void deleteLine(UUID tenant, long run, Line line) {
    RunProblem.changed(jdbc.update("""
        DELETE FROM payroll_run_lines WHERE tenant_id = :tenant AND run_id = :run AND id = :id AND version = :version
        """, lineParams(tenant, run, line)));
  }

  private void updateLine(String columns, MapSqlParameterSource p) {
    RunProblem.changed(jdbc.update("UPDATE payroll_run_lines SET " + columns + """
        , version = version + 1, updated_at = now()
        WHERE tenant_id = :tenant AND run_id = :run AND id = :id AND version = :version
        """, p));
  }

  /** 줄 항목의 저장된 이름·종류·금액을 읽고 법정 공제 식별에 필요한 원본 코드만 조인한다. */
  Map<Long, List<Item>> items(UUID tenant, long run) {
    return jdbc.query("""
        SELECT i.*, e.code, e.system_yn, e.nontax_limit FROM payroll_run_line_items i
        JOIN payroll_run_lines l ON l.tenant_id = i.tenant_id AND l.id = i.line_id
        JOIN payroll_elements e ON e.tenant_id = i.tenant_id AND e.id = i.element_id
        WHERE l.tenant_id = :tenant AND l.run_id = :run
        ORDER BY i.line_id, CASE WHEN i.kind = 'PAYMENT' THEN 0 ELSE 1 END, i.sort_order, i.element_id
        """, params(tenant, run), rs -> {
          var result = new HashMap<Long, List<Item>>();
          while (rs.next()) {
            var element = new Element(rs.getLong("element_id"), rs.getString("code"), rs.getString("element_name"),
                rs.getString("kind"), yes(rs, "taxable_yn"), yes(rs, "system_yn"), won(rs, "nontax_limit"),
                null, null, null, null, rs.getInt("sort_order"));
            var item = new Item(rs.getLong("id"), rs.getLong("line_id"), element, rs.getLong("calculated_amount"),
                rs.getLong("amount"), rs.getString("calc_detail"), yes(rs, "edited_yn"), rs.getString("edit_reason"),
                rs.getObject("edited_by", UUID.class), rs.getInt("version"));
            result.computeIfAbsent(item.lineId(), ignored -> new ArrayList<>()).add(item);
          }
          return result;
        });
  }

  /** 계산 결과는 남은 셀의 ID를 보존하고, 새로운 셀만 추가한다. */
  void saveItem(UUID tenant, Item item) {
    var e = item.element();
    var p = itemParams(tenant, item).addValue("element", e.id()).addValue("name", e.name()).addValue("kind", e.kind())
        .addValue("taxable", yn(e.taxable())).addValue("order", e.sortOrder()).addValue("calculated", item.calculated())
        .addValue("amount", item.amount()).addValue("detail", item.detail()).addValue("edited", yn(item.edited()))
        .addValue("reason", item.reason()).addValue("actor", item.editedBy());
    if (item.id() == 0) {
      jdbc.update("""
          INSERT INTO payroll_run_line_items(tenant_id, line_id, element_id, element_name, kind, taxable_yn,
            sort_order, calculated_amount, amount, calc_detail, edited_yn, edit_reason, edited_by)
          VALUES (:tenant, :line, :element, :name, :kind, :taxable, :order, :calculated,
            :amount, :detail, :edited, :reason, :actor)
          """, p);
    } else {
      RunProblem.changed(jdbc.update("""
          UPDATE payroll_run_line_items SET element_name = :name, kind = :kind, taxable_yn = :taxable, sort_order = :order,
            calculated_amount = :calculated, amount = :amount, calc_detail = :detail, edited_yn = :edited,
            edit_reason = :reason, edited_by = :actor, updated_at = now(), version = version + 1
          WHERE tenant_id = :tenant AND line_id = :line AND id = :id AND version = :version
          """, p));
    }
  }

  /** 제외·대상 삭제·항목 재구성으로 빠진 셀을 회사·줄·버전 조건으로 제거한다. */
  void deleteItem(UUID tenant, Item item) {
    RunProblem.changed(jdbc.update("""
        DELETE FROM payroll_run_line_items WHERE tenant_id = :tenant AND line_id = :line AND id = :id AND version = :version
        """, itemParams(tenant, item)));
  }

  /** 계산에 쓰기로 선정한 배정의 금액·가족 및 보험 값을 읽는다. */
  PayForm payForm(UUID tenant, long assignment) {
    return jdbc.queryForObject("""
        SELECT * FROM payroll_assignments WHERE tenant_id = :tenant AND id = :id
        """, Map.of("tenant", tenant, "id", assignment), (rs, n) -> new PayForm(rs.getString("input_mode"),
        rs.getLong("base_amount"), yes(rs, "pension_yn"), yes(rs, "health_yn"), yes(rs, "employment_yn"),
        rs.getObject("insurance_acquired_date", LocalDate.class), rs.getObject("insurance_lost_date", LocalDate.class),
        rs.getInt("tax_family_count"), rs.getInt("tax_child_count"), rs.getInt("withholding_rate")));
  }

  /** 배정의 체계 항목에 개인 추가·제외를 적용하고 사용 중 항목만 계산 대상으로 보낸다. */
  List<Element> elements(UUID tenant, long assignment) {
    return jdbc.query("""
        SELECT e.*, s.default_amount, COALESCE(s.default_rate, e.calc_rate) AS rate,
               i.amount AS personal, COALESCE(s.sort_order, e.sort_order) AS item_order
        FROM payroll_assignments a
        JOIN payroll_elements e ON e.tenant_id = a.tenant_id
        LEFT JOIN payroll_structure_items s ON s.tenant_id = a.tenant_id
          AND s.structure_id = a.structure_id AND s.element_id = e.id
        LEFT JOIN payroll_assignment_items i ON i.tenant_id = a.tenant_id
          AND i.assignment_id = a.id AND i.element_id = e.id
        WHERE a.tenant_id = :tenant AND a.id = :id AND e.use_yn = 'Y'
          AND (i.action = 'ADD' OR (s.id IS NOT NULL AND i.id IS NULL))
        ORDER BY CASE WHEN e.kind = 'PAYMENT' THEN 0 ELSE 1 END, item_order, e.id
        """, Map.of("tenant", tenant, "id", assignment), (rs, n) -> new Element(rs.getLong("id"), rs.getString("code"),
        rs.getString("name"), rs.getString("kind"), yes(rs, "taxable_yn"), yes(rs, "system_yn"),
        won(rs, "nontax_limit"), rs.getString("calc_type"), won(rs, "default_amount"), rs.getBigDecimal("rate"),
        won(rs, "personal"), rs.getInt("item_order")));
  }

  /** 직전 귀속월의 확정 정기 정산만 비교 기준으로 쓴다. */
  Long previousTotal(UUID tenant, YearMonth month) {
    return jdbc.query("""
        SELECT total_net FROM payroll_runs WHERE tenant_id = :tenant AND pay_month = :month
          AND run_type = 'REGULAR' AND status IN ('CONFIRMED', 'SENT')
        """, previousParams(tenant, month), rs -> rs.next() ? rs.getLong(1) : null);
  }

  Map<Long, Long> previousLines(UUID tenant, YearMonth month) {
    return jdbc.query("""
        SELECT l.employee_id, l.total_net FROM payroll_runs r
        JOIN payroll_run_lines l ON l.tenant_id = r.tenant_id AND l.run_id = r.id
        WHERE r.tenant_id = :tenant AND r.pay_month = :month AND r.run_type = 'REGULAR'
          AND r.status IN ('CONFIRMED', 'SENT')
        """, previousParams(tenant, month), rs -> {
          var result = new HashMap<Long, Long>();
          while (rs.next()) result.put(rs.getLong(1), rs.getLong(2));
          return result;
        });
  }

  /** 같은 귀속월에 확정된 정기 포함 줄의 최종 지급액에서 과세 기준을 구한다. */
  Map<Long, Long> regularTaxable(UUID tenant, YearMonth month) {
    return jdbc.query("""
        SELECT l.employee_id, coalesce(sum(CASE WHEN i.taxable_yn = 'Y' THEN i.amount
          ELSE greatest(0, i.amount - coalesce(e.nontax_limit, 0)) END), 0) AS taxable
        FROM payroll_runs r
        JOIN payroll_run_lines l ON l.tenant_id = r.tenant_id AND l.run_id = r.id
        LEFT JOIN payroll_run_line_items i ON i.tenant_id = l.tenant_id AND i.line_id = l.id AND i.kind = 'PAYMENT'
        LEFT JOIN payroll_elements e ON e.tenant_id = i.tenant_id AND e.id = i.element_id
        WHERE r.tenant_id = :tenant AND r.pay_month = :month AND r.run_type = 'REGULAR'
          AND r.status IN ('CONFIRMED', 'SENT') AND l.included_yn = 'Y'
        GROUP BY l.employee_id
        """, Map.of("tenant", tenant, "month", month.toString()), rs -> {
          var result = new HashMap<Long, Long>();
          while (rs.next()) result.put(rs.getLong("employee_id"), rs.getBigDecimal("taxable").longValueExact());
          return result;
        });
  }

  /** 줄의 포함 합계를 다시 집계하면서 상태와 정산 버전을 한 번만 올린다. */
  void finish(UUID tenant, Run run, Step next, UUID confirmedBy, boolean bump) {
    RunProblem.changed(jdbc.update("""
        UPDATE payroll_runs r SET status = :status, total_payment = totals.pay, total_deduction = totals.deduction,
          total_net = totals.net, headcount = totals.people, updated_at = now(), version = version + :bump,
          confirmed_by = CASE WHEN :status = 'CONFIRMED' THEN CAST(:actor AS uuid) ELSE r.confirmed_by END,
          confirmed_at = CASE WHEN :status = 'CONFIRMED' THEN now() ELSE r.confirmed_at END
        FROM (SELECT coalesce(sum(total_payment),0) AS pay, coalesce(sum(total_deduction),0) AS deduction,
              coalesce(sum(total_net),0) AS net, count(*) AS people FROM payroll_run_lines
              WHERE tenant_id = :tenant AND run_id = :run AND included_yn = 'Y') totals
        WHERE r.tenant_id = :tenant AND r.id = :run AND r.version = :version
        """, params(tenant, run.id()).addValue("version", run.version()).addValue("status", next.name())
        .addValue("actor", confirmedBy).addValue("bump", bump ? 1 : 0)));
  }

  /** 단계 변경과 같은 트랜잭션으로 이력을 한 줄 삽입한다. */
  void log(UUID tenant, long run, Step step, String action, String reason, UUID actor) {
    jdbc.update("""
        INSERT INTO payroll_run_step_logs(tenant_id, run_id, step, action, reason, acted_by)
        VALUES (:tenant, :run, :step, :action, :reason, :actor)
        """, params(tenant, run).addValue("step", step.name()).addValue("action", action)
        .addValue("reason", reason).addValue("actor", actor));
  }

  List<StepLog> logs(UUID tenant, long run) {
    return jdbc.query("""
        SELECT step, action, reason, acted_by, acted_at FROM payroll_run_step_logs
        WHERE tenant_id = :tenant AND run_id = :run ORDER BY acted_at, id
        """, params(tenant, run), (rs, n) -> new StepLog(Step.valueOf(rs.getString("step")),
        rs.getString("action"), rs.getString("reason"), rs.getObject("acted_by", UUID.class),
        rs.getObject("acted_at", OffsetDateTime.class)));
  }

  /** 단계 기록은 보존이 원칙이다. 확정 전 EXTRA를 정산 자체가 없던 것으로 삭제할 때만 함께 지운다. */
  void deleteExtra(UUID tenant, Run run) {
    var p = params(tenant, run.id()).addValue("version", run.version());
    jdbc.update("DELETE FROM payroll_run_step_logs WHERE tenant_id = :tenant AND run_id = :run", p);
    RunProblem.changed(jdbc.update("""
        DELETE FROM payroll_runs WHERE tenant_id = :tenant AND id = :run AND version = :version
          AND run_type = 'EXTRA' AND status IN ('TARGET', 'REVIEW')
        """, p));
  }

  private Run run(ResultSet rs) throws SQLException {
    return new Run(rs.getLong("id"), rs.getString("run_type"), rs.getString("extra_kind"), rs.getString("name"),
        YearMonth.parse(rs.getString("pay_month")), rs.getObject("pay_date", LocalDate.class),
        rs.getObject("period_from", LocalDate.class), rs.getObject("period_to", LocalDate.class),
        rs.getObject("structure_id", Long.class), Step.valueOf(rs.getString("status")), rs.getInt("headcount"),
        rs.getLong("total_payment"), rs.getLong("total_deduction"), rs.getLong("total_net"),
        rs.getObject("confirmed_at", OffsetDateTime.class), rs.getInt("version"));
  }

  private static Long won(ResultSet rs, String field) throws SQLException {
    var amount = rs.getBigDecimal(field);
    return amount == null ? null : amount.longValueExact();
  }

  private static boolean yes(ResultSet rs, String field) throws SQLException { return "Y".equals(rs.getString(field)); }
  private static String yn(boolean value) { return value ? "Y" : "N"; }

  private MapSqlParameterSource params(UUID tenant, long id) {
    return new MapSqlParameterSource("tenant", tenant).addValue("run", id);
  }

  private MapSqlParameterSource lineParams(UUID tenant, long run, Line line) {
    return params(tenant, run).addValue("id", line.id()).addValue("version", line.version());
  }

  private MapSqlParameterSource itemParams(UUID tenant, Item item) {
    return new MapSqlParameterSource("tenant", tenant).addValue("line", item.lineId())
        .addValue("id", item.id()).addValue("version", item.version());
  }

  private MapSqlParameterSource personParams(MapSqlParameterSource p, Person person) {
    return p.addValue("empNo", person.empNo()).addValue("name", person.name()).addValue("depId", person.departmentId())
        .addValue("depName", person.departmentName()).addValue("grade", person.gradeName()).addValue("position", person.positionName());
  }

  private Map<String, Object> previousParams(UUID tenant, YearMonth month) {
    return Map.of("tenant", tenant, "month", month.minusMonths(1).toString());
  }
}

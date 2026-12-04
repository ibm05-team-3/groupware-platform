package com.goodlifecoder.groupware.assignment;

import com.goodlifecoder.groupware.common.YnConverter;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 배정 서비스의 토큰 회사 안에서 배정, 체계, 개인 항목을 연결한다. */
@Repository
public class AssignmentRepository {
  private static final YnConverter YN = new YnConverter();
  private static final String ASSIGNMENTS = """
      SELECT a.*, s.name AS structure_name FROM payroll_assignments a
      JOIN payroll_structures s ON s.tenant_id = a.tenant_id AND s.id = a.structure_id
      WHERE a.tenant_id = :tenant
      """;
  private final NamedParameterJdbcTemplate jdbc;

  public AssignmentRepository(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** HR 페이지의 직원 ID 목록에 해당하는 현재 배정을 한 번에 읽는다. */
  List<Row> current(UUID tenant, List<Long> employees) {
    if (employees.isEmpty()) return List.of();
    return jdbc.query(ASSIGNMENTS + " AND a.employee_id IN (:employees) AND a.end_date IS NULL",
        Map.of("tenant", tenant, "employees", employees), (rs, n) -> row(rs));
  }

  /** 상세 화면의 현재 배정과 종료 이력을 시작일 내림차순으로 읽는다. */
  List<Row> history(UUID tenant, long employee) {
    return jdbc.query(ASSIGNMENTS + """
        AND a.employee_id = :employee ORDER BY a.start_date DESC, a.id DESC
        """, Map.of("tenant", tenant, "employee", employee), (rs, n) -> row(rs));
  }

  /** 현재 배정의 개인 항목에 같은 회사의 급여 항목명을 붙인다. */
  List<AssignmentView.Item> items(UUID tenant, long assignment) {
    return jdbc.query("""
        SELECT i.element_id, e.name, i.action, i.amount FROM payroll_assignment_items i
        JOIN payroll_elements e ON e.tenant_id = i.tenant_id AND e.id = i.element_id
        WHERE i.tenant_id = :tenant AND i.assignment_id = :assignment ORDER BY i.element_id
        """, assignmentParams(tenant, assignment),
        (rs, n) -> new AssignmentView.Item(rs.getLong("element_id"), rs.getString("name"),
            rs.getString("action"), rs.getBigDecimal("amount")));
  }

  /** 다른 급여 저장과 충돌하지 않도록 현재 배정을 토큰 회사와 직원으로 잠근다. */
  Row lockCurrent(UUID tenant, long employee) {
    return jdbc.query(ASSIGNMENTS + """
        AND a.employee_id = :employee AND a.end_date IS NULL FOR UPDATE OF a
        """, Map.of("tenant", tenant, "employee", employee), rs -> rs.next() ? row(rs) : null);
  }

  /** GP-39 저장과 같은 체계 행에서 잠금을 잡아 검증한 폼·항목 정책이 저장 중 바뀌지 않게 한다. */
  Structure lockStructure(UUID tenant, long id) {
    return findStructure(tenant, id, true);
  }

  /** 저장은 정책을 잠그고, 계산 미리보기는 같은 트랜잭션 스냅샷에서 지급일 규칙도 읽는다. */
  Structure findStructure(UUID tenant, long id, boolean lock) {
    return jdbc.query("""
        SELECT pay_type, annual_input_yn, use_yn, pay_day_rule, period_start_day FROM payroll_structures
        WHERE tenant_id = :tenant AND id = :id
        """ + (lock ? " FOR SHARE" : ""), Map.of("tenant", tenant, "id", id), rs -> rs.next() ? new Structure(
        rs.getString("pay_type"), YN.convertToEntityAttribute(rs.getString("annual_input_yn")),
        YN.convertToEntityAttribute(rs.getString("use_yn")), rs.getString("pay_day_rule"),
        rs.getInt("period_start_day")) : null);
  }

  /** 체계 항목과 요청의 개인 항목만 같은 회사에서 조회해 계산 및 정책 검사에 전달한다. */
  List<AssignmentPreviewQuery.Element> previewElements(UUID tenant, long structure, List<Long> ids) {
    String where = ids.isEmpty() ? "i.id IS NOT NULL" : "(i.id IS NOT NULL OR e.id IN (:ids))";
    return jdbc.query("""
        SELECT e.id, e.code, e.name, e.kind, e.calc_type, e.taxable_yn, e.nontax_limit, e.system_yn,
               e.use_yn, i.required_yn, i.default_amount, COALESCE(i.default_rate, e.calc_rate) AS rate
        FROM payroll_elements e
        LEFT JOIN payroll_structure_items i
          ON i.tenant_id = e.tenant_id AND i.element_id = e.id AND i.structure_id = :structure
        WHERE e.tenant_id = :tenant AND
        """ + " " + where + " ORDER BY COALESCE(i.sort_order, e.sort_order), e.code",
        Map.of("tenant", tenant, "structure", structure, "ids", ids), (rs, n) -> new AssignmentPreviewQuery.Element(
            rs.getLong("id"), rs.getString("code"), rs.getString("name"), rs.getString("kind"),
            rs.getString("calc_type"), YN.convertToEntityAttribute(rs.getString("taxable_yn")),
            nullableWon(rs, "nontax_limit"), YN.convertToEntityAttribute(rs.getString("system_yn")),
            YN.convertToEntityAttribute(rs.getString("use_yn")), YN.convertToEntityAttribute(rs.getString("required_yn")),
            nullableWon(rs, "default_amount"), rs.getBigDecimal("rate")));
  }

  /** NUMERIC으로 저장된 선택 금액을 null을 유지해 원 단위 정수로 읽는다. */
  private static Long nullableWon(ResultSet rs, String column) throws SQLException {
    var value = rs.getBigDecimal(column);
    return value == null ? null : value.longValueExact();
  }

  /** 체계에 포함된 항목과 제외 불가 여부를 읽는다. 부모 체계를 잠근 다음 호출한다. */
  Map<Long, Boolean> structureItems(UUID tenant, long id) {
    return jdbc.query("""
        SELECT element_id, required_yn FROM payroll_structure_items
        WHERE tenant_id = :tenant AND structure_id = :id
        """, Map.of("tenant", tenant, "id", id), rs -> {
      var items = new java.util.HashMap<Long, Boolean>();
      while (rs.next()) items.put(rs.getLong("element_id"), YN.convertToEntityAttribute(rs.getString("required_yn")));
      return items;
    });
  }

  /** 같은 회사 항목을 ID 순서로 잠그고 현재 사용 상태를 반환한다. */
  Map<Long, Boolean> lockElements(UUID tenant, List<Long> elements) {
    if (elements.isEmpty()) return Map.of();
    return jdbc.query("""
        SELECT id, use_yn FROM payroll_elements WHERE tenant_id = :tenant AND id IN (:elements)
        ORDER BY id FOR SHARE
        """, Map.of("tenant", tenant, "elements", elements), rs -> {
      var items = new java.util.HashMap<Long, Boolean>();
      while (rs.next()) items.put(rs.getLong("id"), YN.convertToEntityAttribute(rs.getString("use_yn")));
      return items;
    });
  }

  /** 기존 개인 항목의 행 ID를 읽어 유지할 행을 식별한다. */
  Map<Long, Long> itemIds(UUID tenant, long assignment) {
    return jdbc.query("""
        SELECT id, element_id FROM payroll_assignment_items
        WHERE tenant_id = :tenant AND assignment_id = :assignment
        """, assignmentParams(tenant, assignment), rs -> {
      var items = new java.util.HashMap<Long, Long>();
      while (rs.next()) items.put(rs.getLong("element_id"), rs.getLong("id"));
      return items;
    });
  }

  /** 새 현재 배정을 만들고 개인 항목이 연결될 ID를 돌려준다. */
  long insert(UUID tenant, long employee, AssignmentRequest request, int version) {
    return jdbc.queryForObject("""
        INSERT INTO payroll_assignments
          (tenant_id, employee_id, structure_id, input_mode, base_amount, start_date, tax_family_count,
           tax_child_count, withholding_rate, pension_yn, health_yn, employment_yn, insurance_acquired_date,
           insurance_lost_date, remark, version)
        VALUES (:tenant, :employee, :structure, :mode, :amount, :start, :family, :children, :rate,
                :pension, :health, :employment, :acquired, :lost, :remark, :version)
        RETURNING id
        """, formParams(new MapSqlParameterSource("tenant", tenant).addValue("employee", employee), request)
            .addValue("version", version),
        Long.class);
  }

  /** 버전이 일치하는 현재 행에서만 폼을 수정한다. */
  int update(UUID tenant, Row row, AssignmentRequest request) {
    return jdbc.update("""
        UPDATE payroll_assignments SET structure_id = :structure, input_mode = :mode, base_amount = :amount,
          start_date = :start, tax_family_count = :family, tax_child_count = :children, withholding_rate = :rate,
          pension_yn = :pension, health_yn = :health, employment_yn = :employment,
          insurance_acquired_date = :acquired, insurance_lost_date = :lost, remark = :remark,
          updated_at = now(), version = version + 1
        WHERE tenant_id = :tenant AND id = :assignment AND version = :version AND end_date IS NULL
        """, formParams(assignmentParams(tenant, row.id()), request).addValue("version", row.version()));
  }

  /** 기존 현재 행을 새 배정 시작 전날로 닫아 이력으로 보존한다. */
  int close(UUID tenant, Row row, LocalDate end) {
    return jdbc.update("""
        UPDATE payroll_assignments SET end_date = :end, updated_at = now(), version = version + 1
        WHERE tenant_id = :tenant AND id = :assignment AND version = :version AND end_date IS NULL
        """, assignmentParams(tenant, row.id()).addValue("end", end).addValue("version", row.version()));
  }

  /** 부모 배정의 버전 검사 후 기존 행의 ID를 보존하면서 요청과 비교 저장한다. */
  void saveItems(UUID tenant, long assignment, List<AssignmentRequest.Item> items, Map<Long, Long> existing) {
    for (var item : items) {
      Long id = existing.remove(item.elementId());
      var params = assignmentParams(tenant, assignment).addValue("element", item.elementId())
          .addValue("action", item.action()).addValue("amount", "ADD".equals(item.action()) ? item.amount() : null,
              Types.NUMERIC);
      if (id == null) {
        jdbc.update("""
            INSERT INTO payroll_assignment_items(tenant_id, assignment_id, element_id, action, amount)
            VALUES (:tenant, :assignment, :element, :action, :amount)
            """, params);
      } else {
        jdbc.update("""
            UPDATE payroll_assignment_items SET action = :action, amount = :amount, updated_at = now()
            WHERE tenant_id = :tenant AND assignment_id = :assignment AND id = :id
            """, params.addValue("id", id));
      }
    }
    if (!existing.isEmpty()) {
      jdbc.update("""
          DELETE FROM payroll_assignment_items
          WHERE tenant_id = :tenant AND assignment_id = :assignment AND id IN (:ids)
          """, assignmentParams(tenant, assignment).addValue("ids", existing.values()));
    }
  }

  private MapSqlParameterSource formParams(MapSqlParameterSource params, AssignmentRequest request) {
    return params.addValue("structure", request.structureId()).addValue("mode", request.inputMode())
        .addValue("amount", request.baseAmount()).addValue("start", request.startDate())
        .addValue("family", request.taxFamilyCount()).addValue("children", request.taxChildCount())
        .addValue("rate", request.withholdingRate()).addValue("pension", YN.convertToDatabaseColumn(!Boolean.FALSE.equals(request.pension())))
        .addValue("health", YN.convertToDatabaseColumn(!Boolean.FALSE.equals(request.health())))
        .addValue("employment", YN.convertToDatabaseColumn(!Boolean.FALSE.equals(request.employment())))
        .addValue("acquired", request.insuranceAcquiredDate(), Types.DATE)
        .addValue("lost", request.insuranceLostDate(), Types.DATE).addValue("remark", request.remark());
  }

  private static MapSqlParameterSource assignmentParams(UUID tenant, long assignment) {
    return new MapSqlParameterSource("tenant", tenant).addValue("assignment", assignment);
  }

  private static Row row(ResultSet rs) throws SQLException {
    return new Row(rs.getLong("id"), rs.getLong("employee_id"), rs.getLong("structure_id"),
        rs.getString("structure_name"), rs.getString("input_mode"), rs.getBigDecimal("base_amount"),
        rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class),
        rs.getInt("tax_family_count"), rs.getInt("tax_child_count"), rs.getInt("withholding_rate"),
        YN.convertToEntityAttribute(rs.getString("pension_yn")), YN.convertToEntityAttribute(rs.getString("health_yn")),
        YN.convertToEntityAttribute(rs.getString("employment_yn")), rs.getObject("insurance_acquired_date", LocalDate.class),
        rs.getObject("insurance_lost_date", LocalDate.class), rs.getString("remark"), rs.getInt("version"));
  }

  record Row(long id, long employeeId, long structureId, String structureName, String inputMode,
      BigDecimal baseAmount, LocalDate startDate, LocalDate endDate, int taxFamilyCount, int taxChildCount,
      int withholdingRate, boolean pension, boolean health, boolean employment, LocalDate acquired,
      LocalDate lost, String remark, int version) {}

  record Structure(String payType, boolean annualInput, boolean use, String payDayRule, int periodStartDay) {}
}

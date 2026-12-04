package com.goodlifecoder.groupware.assignment;

import com.goodlifecoder.groupware.common.YnConverter;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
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
}

package com.goodlifecoder.groupware.structure;

import com.goodlifecoder.groupware.common.YnConverter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** StructureService의 토큰 테넌트를 모든 체계·항목·배정·정산 SQL에 적용한다. */
@Repository
public class StructureRepository {
  private static final YnConverter YN = new YnConverter();

  private final NamedParameterJdbcTemplate jdbc;

  public StructureRepository(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** 왼쪽 목록에 현재 배정 수를 붙인다. 사용 여부가 주어질 때만 목록을 제한한다. */
  List<StructureView.Summary> list(UUID tenant, Boolean use) {
    String sql = """
        SELECT s.id, s.name, s.pay_type, s.annual_input_yn, s.use_yn, s.version,
               (SELECT count(*) FROM payroll_assignments a
                WHERE a.tenant_id = s.tenant_id AND a.structure_id = s.id
                  AND a.end_date IS NULL) AS headcount
        FROM payroll_structures s
        WHERE s.tenant_id = :tenant
        """;
    if (use != null) sql += " AND s.use_yn = :use";
    return jdbc.query(
        sql + " ORDER BY s.name",
        new MapSqlParameterSource("tenant", tenant).addValue("use", YN.convertToDatabaseColumn(use)),
        (rs, row) -> new StructureView.Summary(
            rs.getLong("id"), rs.getString("name"), rs.getString("pay_type"),
            YN.convertToEntityAttribute(rs.getString("annual_input_yn")), rs.getLong("headcount"),
            YN.convertToEntityAttribute(rs.getString("use_yn")), rs.getInt("version")));
  }

  /**
   * 기본 설정·항목·미확정 정산 표시를 한 SQL로 읽어 같은 시점의 상세 응답을 만든다.
   * 항목이 비어 있어도 체계 행을 유지하고, 회사별 정산의 체계가 비어 있으면 전체에 적용한다.
   */
  Optional<StructureView> find(UUID tenant, long structureId) {
    return jdbc.query("""
        SELECT s.id, s.name, s.pay_type, s.annual_input_yn, s.pay_day_rule, s.period_start_day,
               s.attendance_mode, s.payslip_footer, s.remark, s.use_yn, s.version,
               i.id AS item_id, i.element_id, e.code AS element_code, e.name AS element_name,
               e.kind, e.use_yn AS element_use_yn, i.default_amount, i.default_rate,
               i.required_yn, i.sort_order,
               EXISTS(SELECT 1 FROM payroll_runs r
                      WHERE r.tenant_id = s.tenant_id
                        AND (r.structure_id = s.id OR r.structure_id IS NULL)
                        AND r.status IN ('TARGET', 'ATTENDANCE', 'REVIEW')) AS draft_run_exists
        FROM payroll_structures s
        LEFT JOIN payroll_structure_items i ON i.tenant_id = s.tenant_id AND i.structure_id = s.id
        LEFT JOIN payroll_elements e ON e.tenant_id = i.tenant_id AND e.id = i.element_id
        WHERE s.tenant_id = :tenant AND s.id = :structure
        ORDER BY CASE e.kind WHEN 'PAYMENT' THEN 0 ELSE 1 END, i.sort_order, e.code
        """, structureParams(tenant, structureId), rs -> {
      if (!rs.next()) return Optional.empty();
      var items = new ArrayList<StructureView.Item>();
      var detail = new StructureView(
          rs.getLong("id"), rs.getString("name"), rs.getString("pay_type"),
          YN.convertToEntityAttribute(rs.getString("annual_input_yn")), rs.getString("pay_day_rule"),
          rs.getInt("period_start_day"), rs.getString("attendance_mode"), rs.getString("payslip_footer"),
          rs.getString("remark"), YN.convertToEntityAttribute(rs.getString("use_yn")),
          rs.getInt("version"), items, rs.getBoolean("draft_run_exists"));
      do {
        Long itemId = rs.getObject("item_id", Long.class);
        if (itemId != null) {
          items.add(new StructureView.Item(
              itemId, rs.getLong("element_id"), rs.getString("element_code"),
              rs.getString("element_name"), rs.getString("kind"),
              YN.convertToEntityAttribute(rs.getString("element_use_yn")),
              rs.getBigDecimal("default_amount"), rs.getBigDecimal("default_rate"),
              YN.convertToEntityAttribute(rs.getString("required_yn")), rs.getInt("sort_order")));
        }
      } while (rs.next());
      return Optional.of(detail);
    });
  }

  /** 체계 단위 SQL에 토큰의 회사와 경로의 체계 ID를 공통으로 전달한다. */
  private MapSqlParameterSource structureParams(UUID tenant, long structureId) {
    return new MapSqlParameterSource("tenant", tenant).addValue("structure", structureId);
  }
}

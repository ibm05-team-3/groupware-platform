package com.goodlifecoder.groupware.structure;

import com.goodlifecoder.groupware.common.YnConverter;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

  /** 체계 잠금 뒤 버전을 읽는다. 이후 같은 체계를 수정하는 요청은 트랜잭션 종료까지 기다린다. */
  Optional<Integer> lockVersion(UUID tenant, long structureId) {
    return jdbc.query("""
        SELECT version FROM payroll_structures
        WHERE tenant_id = :tenant AND id = :structure FOR UPDATE
        """, structureParams(tenant, structureId),
        rs -> rs.next() ? Optional.of(rs.getInt("version")) : Optional.empty());
  }

  /** 잠근 체계의 기존 항목을 elementId → 체계 항목 id로 읽어 비교 저장에 사용한다. */
  Map<Long, Long> findItemIds(UUID tenant, long structureId) {
    return jdbc.query("""
        SELECT id, element_id FROM payroll_structure_items
        WHERE tenant_id = :tenant AND structure_id = :structure
        """, structureParams(tenant, structureId), rs -> {
      var itemIds = new HashMap<Long, Long>();
      while (rs.next()) itemIds.put(rs.getLong("element_id"), rs.getLong("id"));
      return itemIds;
    });
  }

  /**
   * 추가 대상 가운데 같은 회사의 사용 중 항목을 id 순으로 공유 잠금한다.
   * 저장이 끝날 때까지 GP-35의 비활성화·삭제가 기다리므로 검사한 상태로 연결할 수 있다.
   */
  List<Long> lockUsableElements(UUID tenant, List<Long> elementIds) {
    return jdbc.queryForList("""
        SELECT id FROM payroll_elements
        WHERE tenant_id = :tenant AND id IN (:elements) AND use_yn = 'Y'
        ORDER BY id FOR SHARE
        """, new MapSqlParameterSource("tenant", tenant).addValue("elements", elementIds), Long.class);
  }

  /** 토큰 회사와 폼 설정으로 체계를 추가하고 항목 저장에 사용할 새 ID를 반환한다. */
  long insert(UUID tenant, StructureRequest request) {
    return jdbc.queryForObject("""
        INSERT INTO payroll_structures
          (tenant_id, name, pay_type, annual_input_yn, pay_day_rule, period_start_day,
           attendance_mode, payslip_footer, remark, use_yn)
        VALUES (:tenant, :name, :payType, :annualInput, :payDayRule, :periodStartDay,
                :attendanceMode, :payslipFooter, :remark, :use)
        RETURNING id
        """, formParams(new MapSqlParameterSource("tenant", tenant), request), Long.class);
  }

  /** 폼을 갱신한다. 수정 시각과 다음 저장에 사용할 버전은 DB가 기록한다. */
  int update(UUID tenant, long structureId, StructureRequest request) {
    return jdbc.update("""
        UPDATE payroll_structures SET name = :name, pay_type = :payType, annual_input_yn = :annualInput,
          pay_day_rule = :payDayRule, period_start_day = :periodStartDay, attendance_mode = :attendanceMode,
          payslip_footer = :payslipFooter, remark = :remark, use_yn = :use,
          version = version + 1, updated_at = now()
        WHERE tenant_id = :tenant AND id = :structure AND version = :version
        """, formParams(structureParams(tenant, structureId), request));
  }

  /** 새 항목을 같은 회사의 체계와 급여 항목에 연결한다. */
  void insertItem(UUID tenant, long structureId, StructureRequest.Item item) {
    jdbc.update("""
        INSERT INTO payroll_structure_items
          (tenant_id, structure_id, element_id, default_amount, default_rate, required_yn, sort_order)
        VALUES (:tenant, :structure, :element, :amount, :rate, :required, :sortOrder)
        """, itemParams(tenant, structureId, item));
  }

  /** 유지되는 항목의 행 ID를 사용해 체계의 입력값만 갱신한다. 부모 체계의 잠금과 버전 검사 안에서 호출된다. */
  void updateItem(UUID tenant, long structureId, long itemId, StructureRequest.Item item) {
    jdbc.update("""
        UPDATE payroll_structure_items SET default_amount = :amount, default_rate = :rate,
          required_yn = :required, sort_order = :sortOrder, updated_at = now()
        WHERE tenant_id = :tenant AND structure_id = :structure AND id = :item
        """, itemParams(tenant, structureId, item).addValue("item", itemId));
  }

  /** 전체 저장 목록에서 빠진 항목만 같은 회사의 잠긴 체계에서 제거한다. */
  void deleteItem(UUID tenant, long structureId, long itemId) {
    jdbc.update("""
        DELETE FROM payroll_structure_items WHERE tenant_id = :tenant
          AND structure_id = :structure AND id = :item
        """, structureParams(tenant, structureId).addValue("item", itemId));
  }

  /** 잠근 원본으로 새 체계 설정을 만든다. 복제본은 사용 상태와 버전을 초기화한다. */
  long copy(UUID tenant, long structureId, String name) {
    return jdbc.queryForObject("""
        INSERT INTO payroll_structures
          (tenant_id, name, pay_type, annual_input_yn, pay_day_rule, period_start_day,
           attendance_mode, payslip_footer, remark, use_yn, version)
        SELECT tenant_id, :name, pay_type, annual_input_yn, pay_day_rule, period_start_day,
               attendance_mode, payslip_footer, remark, 'Y', 0
        FROM payroll_structures WHERE tenant_id = :tenant AND id = :structure
        RETURNING id
        """, structureParams(tenant, structureId).addValue("name", name), Long.class);
  }

  /**
   * 원본의 모든 항목 설정을 새 체계에 연결한다. 복사 시 FK 잠금도 급여 항목 편집과 같은
   * elementId 순서로 획득한다.
   */
  void copyItems(UUID tenant, long structureId, long copyId) {
    jdbc.update("""
        INSERT INTO payroll_structure_items
          (tenant_id, structure_id, element_id, default_amount, default_rate, required_yn, sort_order)
        SELECT tenant_id, :copy, element_id, default_amount, default_rate, required_yn, sort_order
        FROM payroll_structure_items WHERE tenant_id = :tenant AND structure_id = :structure
        ORDER BY element_id
        """, structureParams(tenant, structureId).addValue("copy", copyId));
  }

  /** 현재·종료된 배정과 모든 상태의 정산에서 삭제할 체계가 사용됐는지 확인한다. */
  boolean inUse(UUID tenant, long structureId) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM payroll_assignments
                      WHERE tenant_id = :tenant AND structure_id = :structure)
            OR EXISTS(SELECT 1 FROM payroll_runs
                      WHERE tenant_id = :tenant AND structure_id = :structure)
        """, structureParams(tenant, structureId), Boolean.class));
  }

  /** 삭제할 체계가 잠겨 있고 현재 버전이 맞으면 자식 항목을 먼저 제거한다. */
  void deleteItems(UUID tenant, long structureId) {
    jdbc.update("""
        DELETE FROM payroll_structure_items WHERE tenant_id = :tenant AND structure_id = :structure
        """, structureParams(tenant, structureId));
  }

  /** 자식 항목을 제거한 체계를 회사와 버전 조건으로 삭제하고 반영 건수를 돌려준다. */
  int delete(UUID tenant, long structureId, int version) {
    return jdbc.update("""
        DELETE FROM payroll_structures
        WHERE tenant_id = :tenant AND id = :structure AND version = :version
        """, structureParams(tenant, structureId).addValue("version", version));
  }

  /** 체계 단위 SQL에 토큰의 회사와 경로의 체계 ID를 공통으로 전달한다. */
  private MapSqlParameterSource structureParams(UUID tenant, long structureId) {
    return new MapSqlParameterSource("tenant", tenant).addValue("structure", structureId);
  }

  /** 폼의 선택값에는 계약의 기본값을 적용하고 허용 필드만 생성·수정 SQL로 보낸다. */
  private MapSqlParameterSource formParams(MapSqlParameterSource params, StructureRequest request) {
    return params
        .addValue("name", request.name())
        .addValue("payType", request.payType())
        .addValue("annualInput", YN.convertToDatabaseColumn(Boolean.TRUE.equals(request.annualInput())))
        .addValue("payDayRule", request.payDayRule())
        .addValue("periodStartDay", request.periodStartDay() == null ? 1 : request.periodStartDay())
        .addValue("attendanceMode", request.attendanceMode() == null ? "MANUAL" : request.attendanceMode())
        .addValue("payslipFooter", request.payslipFooter())
        .addValue("remark", request.remark())
        .addValue("use", YN.convertToDatabaseColumn(!Boolean.FALSE.equals(request.use())))
        .addValue("version", request.version());
  }

  /** 체계 항목의 선택값과 기본값을 생성·수정 SQL에 같은 방식으로 전달한다. */
  private MapSqlParameterSource itemParams(UUID tenant, long structureId, StructureRequest.Item item) {
    return structureParams(tenant, structureId)
        .addValue("element", item.elementId())
        .addValue("amount", item.defaultAmount(), Types.NUMERIC)
        .addValue("rate", item.defaultRate(), Types.NUMERIC)
        .addValue("required", YN.convertToDatabaseColumn(Boolean.TRUE.equals(item.required())))
        .addValue("sortOrder", item.sortOrder() == null ? 0 : item.sortOrder());
  }
}

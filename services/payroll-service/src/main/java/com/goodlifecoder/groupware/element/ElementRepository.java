package com.goodlifecoder.groupware.element;

import java.util.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Service → 명시적 tenant 조건 SQL. JpaTransactionManager와 같은 DataSource 트랜잭션에 참여한다. */
@Repository
public class ElementRepository {
  final NamedParameterJdbcTemplate jdbc;

  public ElementRepository(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Service → 프록시 대상의 공통 JDBC를 반환한다. 필드 직접 접근으로 프록시 상태를 읽지 않는다. */
  public NamedParameterJdbcTemplate jdbc() {
    return jdbc;
  }

  /** 빈 회사에만 기본값 삽입. 동시 최초 요청은 tenant/code 유니크 충돌을 무시한다. */
  public void initialize(UUID tenant) {
    var params = Map.of("tenant", tenant);
    if (jdbc.queryForObject(
            "SELECT count(*) FROM payroll_elements WHERE tenant_id=:tenant", params, Long.class)
        == 0) jdbc.update(ElementDefaults.INSERT, params);
  }

  /** 회사 데이터만 지급→공제·순서·코드로 조회한다. */
  public List<ElementView> list(UUID tenant) {
    return jdbc.query(
        "SELECT * FROM payroll_elements WHERE tenant_id=:tenant ORDER BY CASE kind WHEN 'PAYMENT'"
            + " THEN 0 ELSE 1 END, sort_order,code",
        Map.of("tenant", tenant),
        this::map);
  }

  /** 변경 대상 잠금도 회사+ID로만 찾는다. */
  public ElementView lock(UUID tenant, Long id) {
    return jdbc
        .query(
            "SELECT * FROM payroll_elements WHERE tenant_id=:tenant AND id=:id FOR UPDATE",
            Map.of("tenant", tenant, "id", id),
            this::map)
        .stream()
        .findFirst()
        .orElse(null);
  }

  private ElementView map(java.sql.ResultSet rs, int index) throws java.sql.SQLException {
    return new ElementView(
        rs.getObject("id", Long.class),
        rs.getString("code"),
        rs.getString("name"),
        rs.getString("kind"),
        rs.getString("category"),
        "Y".equals(rs.getString("taxable_yn")),
        rs.getString("nontax_code"),
        rs.getBigDecimal("nontax_limit"),
        rs.getString("calc_type"),
        rs.getBigDecimal("calc_rate"),
        rs.getString("formula_text"),
        "Y".equals(rs.getString("ordinary_wage_yn")),
        "Y".equals(rs.getString("system_yn")),
        rs.getObject("sort_order", Integer.class),
        rs.getString("remark"),
        "Y".equals(rs.getString("use_yn")),
        rs.getObject("version", Integer.class));
  }
}

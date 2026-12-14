package com.goodlifecoder.groupware.rule;

import static com.goodlifecoder.groupware.rule.RuleSnapshot.*;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

/** 기준일로 공통 세액표·보험 요율을 조회해 계산기의 입력을 구성한다. 세 테이블은 모든 회사가 공유한다. */
@Repository
public class RuleRepository {
  private final NamedParameterJdbcTemplate jdbc;

  public RuleRepository(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** 기준일에 시행 중인 최신 세액표·자녀 공제와 보험별 요율을 한번 읽어 재사용 가능한 스냅샷으로 만든다. */
  public RuleSnapshot snapshot(LocalDate payDate, boolean includeTax) {
    TaxTable table = null;
    if (includeTax) {
      LocalDate date = latestTaxDate(payDate);
      var rows = new TreeMap<Integer, TaxRow>();
      taxRows(date, null, null).forEach(row -> rows.put(row.salaryFrom(), row));
      LocalDate childDate = latestDate("payroll_tax_child_deductions", payDate, "자녀 공제표");
      table = new TaxTable(date, salary -> {
        if (salary > Integer.MAX_VALUE) return Optional.empty();
        var entry = rows.floorEntry((int) salary);
        return entry == null || salary >= entry.getValue().salaryTo()
            ? Optional.empty() : Optional.of(entry.getValue());
      }, childDeductions(childDate));
    }
    var rates = new EnumMap<InsuranceType, InsuranceRate>(InsuranceType.class);
    jdbc.query("""
        SELECT DISTINCT ON (insurance_type) * FROM payroll_insurance_rates
        WHERE start_date <= :payDate AND (end_date IS NULL OR end_date >= :payDate)
        ORDER BY insurance_type, start_date DESC
        """, Map.of("payDate", payDate), (rs, n) -> insuranceRate(rs))
        .forEach(rate -> rates.put(rate.insuranceType(), rate));
    return new RuleSnapshot(table, rates);
  }

  /** 기준일 이하 최신 시행일. 날짜 생략 시 등록된 최신 시행일을 사용한다. */
  LocalDate latestTaxDate(LocalDate date) {
    return latestDate("payroll_tax_table_rows", date, "간이세액표");
  }

  /** 급여 구간과 요청 범위의 겹침을 기준으로 조회하고 월급여 하한순으로 응답한다. */
  List<TaxRow> taxRows(LocalDate date, Integer from, Integer to) {
    String sql = """
        SELECT salary_from, salary_to, tax_by_family FROM payroll_tax_table_rows
        WHERE effective_date = :date
        """;
    if (from != null) sql += " AND salary_to > :from";
    if (to != null) sql += " AND salary_from <= :to";
    return jdbc.query(sql + " ORDER BY salary_from",
        new MapSqlParameterSource("date", date).addValue("from", from).addValue("to", to), (rs, n) ->
            new TaxRow(rs.getInt("salary_from"), rs.getInt("salary_to"),
                Arrays.asList((Integer[]) rs.getArray("tax_by_family").getArray())));
  }

  /** 시행일별 행 수를 최근 시행일 순서로 반환한다. */
  List<TaxVersion> versions() {
    return jdbc.query("""
        SELECT effective_date, count(*) AS rows FROM payroll_tax_table_rows
        GROUP BY effective_date ORDER BY effective_date DESC
        """, (rs, n) -> new TaxVersion(rs.getObject("effective_date", LocalDate.class), rs.getLong("rows")));
  }

  /** 지정 시행일(또는 최신 시행일)의 자녀 1·2명과 추가 1명당 공제를 읽는다. */
  ChildDeduction childDeductions(LocalDate date) {
    LocalDate effective = date == null ? latestDate("payroll_tax_child_deductions", null, "자녀 공제표") : date;
    return jdbc.query("""
        SELECT child_count, deduction, extra_per_child FROM payroll_tax_child_deductions
        WHERE effective_date = :date ORDER BY child_count
        """, Map.of("date", effective), rs -> {
      if (!rs.next() || rs.getInt("child_count") != 1) throw new MissingRuleException("자녀 1명 공제표");
      int oneChild = rs.getInt("deduction");
      if (!rs.next() || rs.getObject("extra_per_child", Integer.class) == null) {
        throw new MissingRuleException("자녀 2명 이상 공제표");
      }
      return new ChildDeduction(effective, oneChild, rs.getInt("deduction"), rs.getInt("extra_per_child"));
    });
  }

  /** 요청한 연도 중 하루라도 시행된 요율을 모두 반환한다. */
  List<InsuranceRate> insuranceRates(int year) {
    return jdbc.query("""
        SELECT * FROM payroll_insurance_rates
        WHERE start_date <= :to AND (end_date IS NULL OR end_date >= :from)
        ORDER BY insurance_type, start_date
        """, Map.of("from", LocalDate.of(year, 1, 1), "to", LocalDate.of(year, 12, 31)),
        (rs, n) -> insuranceRate(rs));
  }

  /** 시행일 전체를 중복 없이 등록하기 위해 다른 기준표 쓰기를 트랜잭션 종료까지 대기시킨다. */
  boolean taxDateExistsForWrite(LocalDate date) {
    jdbc.getJdbcTemplate().execute("LOCK TABLE payroll_tax_table_rows IN SHARE ROW EXCLUSIVE MODE");
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM payroll_tax_table_rows WHERE effective_date = :date)
        """, Map.of("date", date), Boolean.class));
  }

  /** 검증한 시행일의 전체 행을 PostgreSQL 정수 배열로 일괄 삽입한다. */
  void insertTaxRows(LocalDate date, List<TaxRow> rows) {
    var batch = rows.stream().map(row -> new MapSqlParameterSource("date", date)
        .addValue("from", row.salaryFrom()).addValue("to", row.salaryTo())
        .addValue("family", new SqlArrayValue("integer", row.taxByFamily().toArray())))
        .toArray(MapSqlParameterSource[]::new);
    jdbc.batchUpdate("""
        INSERT INTO payroll_tax_table_rows(effective_date, salary_from, salary_to, tax_by_family)
        VALUES (:date, :from, :to, :family)
        """, batch);
  }

  /** 본사 일괄 저장끼리 기간 상태가 엇갈리지 않도록 쓰기를 잠그고 변경 전 목록을 읽는다. */
  List<InsuranceRate> lockInsuranceRates() {
    jdbc.getJdbcTemplate().execute("LOCK TABLE payroll_insurance_rates IN SHARE ROW EXCLUSIVE MODE");
    return jdbc.query("SELECT * FROM payroll_insurance_rates ORDER BY id", (rs, n) -> insuranceRate(rs));
  }

  /** 대상의 ID로 제거하고 키 변경 후 재삽입에 필요한 원래 생성 시각을 반환한다. */
  OffsetDateTime removeInsuranceRate(long id) {
    return jdbc.queryForObject("DELETE FROM payroll_insurance_rates WHERE id = :id RETURNING created_at",
        Map.of("id", id), OffsetDateTime.class);
  }

  /** 새 요율을 쓰거나, 동일 배치에서 키가 바뀐 기존 행의 ID·생성 시각을 보존한다. */
  void insertInsuranceRate(InsuranceRate rate, OffsetDateTime createdAt) {
    var params = rateParams(rate);
    if (createdAt == null) {
      jdbc.update("""
          INSERT INTO payroll_insurance_rates
            (insurance_type, start_date, end_date, employee_rate, employer_rate, base_min, base_max, remark)
          VALUES (:type, :start, :end, :employee, :employer, :min, :max, :remark)
          """, params);
    } else {
      jdbc.update("""
          INSERT INTO payroll_insurance_rates
            (id, insurance_type, start_date, end_date, employee_rate, employer_rate, base_min, base_max, remark, created_at)
          VALUES (:id, :type, :start, :end, :employee, :employer, :min, :max, :remark, :created)
          """, params.addValue("created", createdAt));
    }
  }

  /** 보험·시작일 키가 그대로인 행의 요율과 기간을 ID로 수정한다. */
  void updateInsuranceRate(InsuranceRate rate) {
    jdbc.update("""
        UPDATE payroll_insurance_rates SET end_date = :end, employee_rate = :employee,
          employer_rate = :employer, base_min = :min, base_max = :max, remark = :remark, updated_at = now()
        WHERE id = :id
        """, rateParams(rate));
  }

  private MapSqlParameterSource rateParams(InsuranceRate rate) {
    return new MapSqlParameterSource("id", rate.id()).addValue("type", rate.insuranceType().name())
        .addValue("start", rate.startDate()).addValue("end", rate.endDate())
        .addValue("employee", rate.employeeRate()).addValue("employer", rate.employerRate())
        .addValue("min", rate.baseMin()).addValue("max", rate.baseMax()).addValue("remark", rate.remark());
  }

  /** 고정된 내부 테이블 이름에만 적용하며 사용자 입력은 기준일 파라미터로 전달한다. */
  private LocalDate latestDate(String table, LocalDate date, String label) {
    String sql = "SELECT max(effective_date) FROM " + table;
    if (date != null) sql += " WHERE effective_date <= :date";
    LocalDate result = jdbc.queryForObject(sql, new MapSqlParameterSource("date", date), LocalDate.class);
    if (result == null) throw new MissingRuleException(label);
    return result;
  }

  private InsuranceRate insuranceRate(ResultSet rs) throws SQLException {
    return new InsuranceRate(rs.getLong("id"), InsuranceType.valueOf(rs.getString("insurance_type")),
        rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class),
        rs.getBigDecimal("employee_rate"), rs.getBigDecimal("employer_rate"),
        nullableWon(rs, "base_min"), nullableWon(rs, "base_max"), rs.getString("remark"));
  }

  /** PostgreSQL NUMERIC(15,0)을 null을 유지한 원 단위 정수로 바꾼다. */
  private Long nullableWon(ResultSet rs, String column) throws SQLException {
    var value = rs.getBigDecimal(column);
    return value == null ? null : value.longValueExact();
  }

  public record TaxVersion(LocalDate effectiveDate, long rows) {}
}

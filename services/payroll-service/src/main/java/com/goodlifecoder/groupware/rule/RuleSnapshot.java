package com.goodlifecoder.groupware.rule;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 지급일로 선택한 공통 기준을 보관한다. 정산과 미리보기는 같은 스냅샷을 여러 직원에게 재사용할 수 있다. */
public record RuleSnapshot(TaxTable taxTable, Map<InsuranceType, InsuranceRate> insuranceRates) {
  public RuleSnapshot {
    insuranceRates = Map.copyOf(insuranceRates);
  }

  /** DB 또는 메모리의 월급여(천원) 구간 조회를 순수 계산기에 전달한다. */
  @FunctionalInterface
  public interface TaxRowLookup {
    Optional<TaxRow> find(long salaryInThousands);
  }

  public record TaxTable(LocalDate effectiveDate, TaxRowLookup rows, ChildDeduction childDeduction) {}

  public record TaxRow(int salaryFrom, int salaryTo, List<Integer> taxByFamily) {
    public TaxRow {
      taxByFamily = List.copyOf(taxByFamily);
    }
  }

  public record ChildDeduction(LocalDate effectiveDate, int oneChild, int twoChildren, int extraPerChild) {}

  public enum InsuranceType {
    NATIONAL_PENSION("국민연금"), HEALTH("건강보험"), LONG_TERM_CARE("장기요양보험"), EMPLOYMENT("고용보험");

    private final String label;

    InsuranceType(String label) {
      this.label = label;
    }

    public String label() {
      return label;
    }
  }

  public record InsuranceRate(Long id, InsuranceType insuranceType, LocalDate startDate, LocalDate endDate,
      BigDecimal employeeRate, BigDecimal employerRate, Long baseMin, Long baseMax, String remark) {}
}

package com.goodlifecoder.groupware.rule;

import static com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceType.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/** 요청의 정답 값은 메모리·PostgreSQL 테스트가 공유한다. */
final class RuleTestCases {
  static final LocalDate MARCH = LocalDate.of(2026, 3, 1);
  static final LocalDate DECEMBER_PAYDAY = LocalDate.of(2026, 12, 25);

  static Stream<TaxCase> tax() {
    return Stream.of(
        new TaxCase("T1", 3_000_000, 1, 0, 100, 74_350, 7_430),
        new TaxCase("T2", 3_000_000, 3, 1, 100, 11_110, 1_110),
        new TaxCase("T3", 3_000_000, 3, 1, 80, 8_880, 880),
        new TaxCase("T4", 3_000_000, 3, 1, 120, 13_330, 1_330),
        new TaxCase("T5", 3_000_000, 1, 3, 100, 0, 0),
        new TaxCase("T6", 10_000_000, 1, 0, 100, 1_507_400, 150_740),
        new TaxCase("T7", 12_000_000, 1, 0, 100, 2_218_400, 221_840),
        new TaxCase("T8", 3_000_000, 12, 0, 100, 0, 0),
        new TaxCase("T9", 769_999, 1, 0, 100, 0, 0),
        new TaxCase("T10", 3_019_999, 1, 0, 100, 74_350, 7_430));
  }

  static Stream<InsuranceCase> insurance() {
    return Stream.of(
        new InsuranceCase("T11", 3_000_000, DECEMBER_PAYDAY, true, 142_500, 107_850L, 14_170L, 27_000L),
        new InsuranceCase("T12", 8_000_000, DECEMBER_PAYDAY, true, 313_020, null, null, null),
        new InsuranceCase("T13", 8_000_000, LocalDate.of(2026, 5, 25), true, 302_570, null, null, null),
        new InsuranceCase("T14", 300_000, DECEMBER_PAYDAY, true, 19_470, null, null, null),
        new InsuranceCase("T15", 3_456_789, DECEMBER_PAYDAY, true, 164_160, 124_270L, 16_320L, 31_110L),
        new InsuranceCase("T16", 3_000_000, DECEMBER_PAYDAY, false, 0, 107_850L, 14_170L, 27_000L));
  }

  static RuleSnapshot memory(LocalDate payday) {
    if (payday.isBefore(MARCH)) return new RuleSnapshot(null, Map.of());
    var rows = List.of(
        new RuleSnapshot.TaxRow(3000, 3020, List.of(74350,56850,31940,26690,21440,17100,13730,10350,6980,3600,0)),
        new RuleSnapshot.TaxRow(10000, 10001,
            List.of(1507400,1431570,1200840,1170840,1140840,1110840,1080840,1050840,1020840,990840,960840)));
    var table = new RuleSnapshot.TaxTable(MARCH, salary -> rows.stream()
        .filter(row -> row.salaryFrom() <= salary && salary < row.salaryTo()).findFirst(),
        new RuleSnapshot.ChildDeduction(MARCH, 20830, 45830, 33330));
    LocalDate july = LocalDate.of(2026, 7, 1);
    boolean firstHalf = payday.isBefore(july);
    return new RuleSnapshot(table, Map.of(
        NATIONAL_PENSION, rate(NATIONAL_PENSION, firstHalf ? 1 : 7, "4.75",
            firstHalf ? 400_000L : 410_000L, firstHalf ? 6_370_000L : 6_590_000L),
        HEALTH, rate(HEALTH, 1, "3.595", null, null),
        LONG_TERM_CARE, rate(LONG_TERM_CARE, 1, "13.14", null, null),
        EMPLOYMENT, rate(EMPLOYMENT, 1, "0.9", null, null)));
  }

  private static RuleSnapshot.InsuranceRate rate(RuleSnapshot.InsuranceType type, int month, String rate,
      Long min, Long max) {
    return new RuleSnapshot.InsuranceRate(null, type, LocalDate.of(2026, month, 1), null,
        new BigDecimal(rate), new BigDecimal(rate), min, max, null);
  }

  record TaxCase(String id, long amount, int family, int children, int ratio, long income, long local) {
    WithholdingCalculator.Input input() {
      return new WithholdingCalculator.Input(amount, family, children, ratio);
    }

    @Override public String toString() { return id; }
  }

  record InsuranceCase(String id, long amount, LocalDate date, boolean enrolled, long pension,
      Long health, Long care, Long employment) {
    InsuranceCalculator.Input input() {
      var month = YearMonth.from(date);
      return new InsuranceCalculator.Input(amount, enrolled, true, true, null, null, month.atDay(1), month.atEndOfMonth());
    }

    @Override public String toString() { return id; }
  }
}

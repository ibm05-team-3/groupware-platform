package com.goodlifecoder.groupware.rule;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 소득세법 시행령 별표 2 제6호의 10,000천원 초과 식을 시행일별로 보관한다. */
final class TaxBracketFormulas {
  private TaxBracketFormulas() {}

  private static final Map<LocalDate, List<Bracket>> BY_DATE = Map.of(LocalDate.of(2026, 3, 1), List.of(
      new Bracket(10_000, 14_000, 25_000, "98", "35"),
      new Bracket(14_000, 28_000, 1_397_000, "98", "38"),
      new Bracket(28_000, 30_000, 6_610_600, "98", "40"),
      new Bracket(30_000, 45_000, 7_394_600, "100", "40"),
      new Bracket(45_000, 87_000, 13_394_600, "100", "42"),
      new Bracket(87_000, Long.MAX_VALUE, 31_034_600, "100", "45")));

  /** 경계 판정은 천원 단위, 초과액에는 원 단위 입력을 적용한다(별표 단위 환산 확인 필요). */
  static Bracket find(LocalDate effectiveDate, long salaryInThousands) {
    return BY_DATE.getOrDefault(effectiveDate, List.of()).stream()
        .filter(bracket -> salaryInThousands <= bracket.to()).findFirst()
        .orElseThrow(() -> new MissingRuleException(effectiveDate + " 간이세액표 10,000천원 초과 식"));
  }

  /** 기준표 화면에 계산에 실제 쓰이는 같은 규칙을 설명 문자열로 전달한다. */
  static List<String> describe(LocalDate effectiveDate) {
    return BY_DATE.getOrDefault(effectiveDate, List.of()).stream().map(Bracket::description).toList();
  }

  record Bracket(long from, long to, long fixed, String adjustment, String rate) {
    BigDecimal extra(long amount) {
      return BigDecimal.valueOf(amount - from * 1000)
          .multiply(new BigDecimal(adjustment).movePointLeft(2))
          .multiply(new BigDecimal(rate).movePointLeft(2)).add(BigDecimal.valueOf(fixed));
    }

    String description() {
      String limit = MoneyMath.amount(from) + "천원 초과"
          + (to == Long.MAX_VALUE ? "" : " " + MoneyMath.amount(to) + "천원 이하");
      String adjusted = "100".equals(adjustment) ? "" : " × " + adjustment + "%";
      return limit + " = 10,000천원 세액 + 초과액" + adjusted + " × " + rate
          + "% + " + MoneyMath.amount(fixed) + "원";
    }
  }
}

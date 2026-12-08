package com.goodlifecoder.groupware.rule;

import java.math.BigDecimal;

/** 정산·미리보기에서 공통 사용하는 순수 원천징수 계산기. 입력과 기준표에서 소득세·지방소득세를 계산한다. */
public final class WithholdingCalculator {
  public record Input(long taxableAmount, int taxFamilyCount, int taxChildCount, int withholdingRate) {}

  public record Result(long incomeTax, long localIncomeTax, long childDeduction,
      String incomeTaxDetail, String localIncomeTaxDetail) {}

  /** 별표 2의 과세급여·가족별 표 세액에서 자녀 공제 후 비율과 절사를 적용한다. */
  public Result calculate(Input input, RuleSnapshot snapshot) {
    var table = snapshot.taxTable();
    if (table == null) throw new MissingRuleException("간이세액표");

    // 1) 별표 2 제6호. 표 구간은 월 과세급여를 천원으로 내린 값으로 고른다.
    long thousands = input.taxableAmount() / 1000;
    long tableTax = 0;
    String basis = "770천원 미만";
    if (thousands >= 770) {
      var row = table.rows().find(Math.min(thousands, 10_000))
          .filter(candidate -> thousands < 10_000 || candidate.salaryFrom() == 10_000)
          .orElseThrow(() -> new MissingRuleException(Math.min(thousands, 10_000) + "천원 간이세액표 구간"));
      int family = input.taxFamilyCount();
      var amounts = row.taxByFamily();
      long familyTax = amounts.get(Math.min(family, 11) - 1);
      // 2) 11명 초과는 10명과 11명 간 차액을 초과 인원수만큼 뺀다.
      if (family > 11) familyTax -= (long) (amounts.get(9) - amounts.get(10)) * (family - 11);
      BigDecimal tax = BigDecimal.valueOf(familyTax);
      basis = "간이세액표 " + MoneyMath.amount(row.salaryFrom()) + "천원 / 가족 " + family + "명";
      if (thousands > 10_000) {
        var bracket = TaxBracketFormulas.find(table.effectiveDate(), thousands);
        tax = tax.add(bracket.extra(input.taxableAmount()));
        basis += " / " + bracket.description();
      }
      tableTax = Math.max(0, MoneyMath.won(tax));
    }

    // 3) 8~20세 자녀 공제를 적용하고, 시행령 제194조 선택 비율 반영 후 10원 미만을 버린다.
    var childRule = table.childDeduction();
    int children = input.taxChildCount();
    long child = switch (children) {
      case 0 -> 0;
      case 1 -> childRule.oneChild();
      default -> childRule.twoChildren() + (long) (children - 2) * childRule.extraPerChild();
    };
    long afterChild = Math.max(0, tableTax - child);
    long income = MoneyMath.tens(MoneyMath.won(BigDecimal.valueOf(afterChild)
        .multiply(BigDecimal.valueOf(input.withholdingRate(), 2))));
    // 4) 지방소득세에는 10원 미만을 버린 소득세의 10%를 사용한다.
    long local = localIncomeTax(income);
    return new Result(income, local, child,
        basis + ": " + MoneyMath.amount(tableTax) + "원 − 자녀 공제 " + MoneyMath.amount(child)
            + "원, 0원 하한 × " + input.withholdingRate() + "% = " + MoneyMath.amount(income) + "원",
        MoneyMath.amount(income) + " × 10% = " + MoneyMath.amount(local) + "원");
  }

  /** 정기와 추가 급여의 지방소득세에 같은 10원 미만 절사를 적용한다. */
  public static long localIncomeTax(long income) {
    return MoneyMath.tens(income / 10);
  }
}

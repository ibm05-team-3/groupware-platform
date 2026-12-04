package com.goodlifecoder.groupware.rule;

import static com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceType.*;
import static org.assertj.core.api.Assertions.*;

import java.time.LocalDate;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/** DB 없이 금액·반올림·누락된 기준을 검증한다. */
class RuleCalculatorTest {
  static Stream<RuleTestCases.TaxCase> tax() { return RuleTestCases.tax(); }
  static Stream<RuleTestCases.InsuranceCase> insurance() { return RuleTestCases.insurance(); }

  @ParameterizedTest(name = "{0} 메모리 세액")
  @MethodSource("tax")
  void taxAnswers(RuleTestCases.TaxCase data) {
    verifyTax(data, RuleTestCases.memory(RuleTestCases.DECEMBER_PAYDAY));
  }

  @ParameterizedTest(name = "{0} 메모리 보험")
  @MethodSource("insurance")
  void insuranceAnswers(RuleTestCases.InsuranceCase data) {
    verifyInsurance(data, RuleTestCases.memory(data.date()));
  }

  @Test
  void t17TaxTableIsMissing() {
    assertThatThrownBy(() -> new WithholdingCalculator().calculate(
        new WithholdingCalculator.Input(3_000_000, 1, 0, 100),
        RuleTestCases.memory(LocalDate.of(2026, 2, 25))))
        .isInstanceOf(MissingRuleException.class).hasMessageContaining("간이세액표");
  }

  @Test
  void highPayRequiresTheActualTenMillionAnchor() {
    var ordinaryRow = new RuleSnapshot.TaxRow(9980, 10001, java.util.Collections.nCopies(11, 500));
    var table = new RuleSnapshot.TaxTable(RuleTestCases.MARCH, amount -> java.util.Optional.of(ordinaryRow),
        new RuleSnapshot.ChildDeduction(RuleTestCases.MARCH, 20830, 45830, 33330));
    assertThatThrownBy(() -> new WithholdingCalculator().calculate(
        new WithholdingCalculator.Input(10_000_000, 1, 0, 100), new RuleSnapshot(table, Map.of())))
        .isInstanceOf(MissingRuleException.class).hasMessageContaining("10000천원");
  }

  @ParameterizedTest
  @CsvSource({
      "10000999,1507400", "10001000,1532740", "14000000,2904400", "14001000,2904770",
      "28001000,8118390", "30001000,8902400", "45001000,14902420", "87001000,32542450"
  })
  void appliesAllSixHighPayTiersAndUsesThousandsForComparison(long salary, long expected) {
    var result = new WithholdingCalculator().calculate(new WithholdingCalculator.Input(salary, 1, 0, 100),
        RuleTestCases.memory(RuleTestCases.DECEMBER_PAYDAY));
    assertThat(result.incomeTax()).isEqualTo(expected);
  }

  @Test
  void insuranceQualificationWindowAndMissingHighPayFormula() {
    var month = LocalDate.of(2026, 12, 1);
    var emptyRules = new RuleSnapshot(null, Map.of());
    for (var input : java.util.List.of(
        new InsuranceCalculator.Input(3_000_000, true, true, true, month.plusMonths(1), null, month, month.plusDays(30)),
        new InsuranceCalculator.Input(3_000_000, true, true, true, null, month.minusDays(1), month, month.plusDays(30)))) {
      var charges = new InsuranceCalculator().calculate(input, emptyRules);
      assertThat(charges.charges().values()).allMatch(charge -> charge.amount() == 0);
    }
    var original = RuleTestCases.memory(RuleTestCases.DECEMBER_PAYDAY);
    var other = new RuleSnapshot.TaxTable(LocalDate.of(2027, 1, 1), original.taxTable().rows(),
        original.taxTable().childDeduction());
    assertThatThrownBy(() -> new WithholdingCalculator().calculate(
        new WithholdingCalculator.Input(12_000_000, 1, 0, 100), new RuleSnapshot(other, Map.of())))
        .isInstanceOf(MissingRuleException.class).hasMessageContaining("초과 식");
  }

  static void verifyTax(RuleTestCases.TaxCase data, RuleSnapshot rules) {
    var result = new WithholdingCalculator().calculate(data.input(), rules);
    assertThat(result.incomeTax()).isEqualTo(data.income());
    assertThat(result.localIncomeTax()).isEqualTo(data.local());
  }

  static void verifyInsurance(RuleTestCases.InsuranceCase data, RuleSnapshot rules) {
    var charges = new InsuranceCalculator().calculate(data.input(), rules).charges();
    assertThat(charges.get(NATIONAL_PENSION).amount()).isEqualTo(data.pension());
    if (data.health() != null) {
      assertThat(charges.get(HEALTH).amount()).isEqualTo(data.health());
      assertThat(charges.get(LONG_TERM_CARE).amount()).isEqualTo(data.care());
      assertThat(charges.get(EMPLOYMENT).amount()).isEqualTo(data.employment());
    }
  }
}

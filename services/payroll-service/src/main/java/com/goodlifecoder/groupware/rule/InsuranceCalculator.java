package com.goodlifecoder.groupware.rule;

import static com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceType.*;

import com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceRate;
import com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** 지급일에 선택한 보험 요율과 화면·정산의 가입 정보로 근로자 부담 보험료를 순수 계산한다. */
public final class InsuranceCalculator {
  public record Input(long taxableAmount, boolean pension, boolean health, boolean employment,
      LocalDate acquiredDate, LocalDate lostDate, LocalDate periodFrom, LocalDate periodTo) {}

  public record Charge(long amount, String calcDetail) {}

  public record Result(Map<InsuranceType, Charge> charges, long pensionBase,
      Map<InsuranceType, LocalDate> rateStartDates) {
    public Result {
      charges = Map.copyOf(charges);
      rateStartDates = Map.copyOf(rateStartDates);
    }
  }

  /** 원천징수 미리보기나 정산에서 보험 네 항목을 모두 계산한다. */
  public Result calculate(Input input, RuleSnapshot rules) {
    return calculate(input, rules, EnumSet.allOf(InsuranceType.class));
  }

  /** 체계가 요청한 보험만 반환한다. 장기요양에는 건강보험료가 먼저 필요하다. */
  public Result calculate(Input input, RuleSnapshot rules, Set<InsuranceType> types) {
    var charges = new EnumMap<InsuranceType, Charge>(InsuranceType.class);
    var dates = new EnumMap<InsuranceType, LocalDate>(InsuranceType.class);
    boolean outsidePeriod = input.acquiredDate() != null && input.acquiredDate().isAfter(input.periodTo())
        || input.lostDate() != null && input.lostDate().isBefore(input.periodFrom());

    // 1) 자격 기간과 정산 기간이 겹칠 때만 부과한다. 월 중 취득 등 공단 세부 기준은 확인 필요.
    long pensionBase = 0;
    if (types.contains(NATIONAL_PENSION)) {
      if (input.pension() && !outsidePeriod) {
        // 2) 고시 제2025-24호·제2026-31호. 천원 단위 기준소득월액을 상·하한으로 보정한다.
        var rate = applied(rules, NATIONAL_PENSION, dates);
        pensionBase = clamp(input.taxableAmount() / 1000 * 1000, rate);
        charges.put(NATIONAL_PENSION, charge(pensionBase, rate));
      } else {
        charges.put(NATIONAL_PENSION, inactive(outsidePeriod));
      }
    }
    if (types.contains(HEALTH) || types.contains(LONG_TERM_CARE)) {
      // 3) 건강보험료를 먼저 10원 미만 버리고 장기요양의 산정 기준으로 쓴다.
      // 2026년 장기요양 0.9448%는 건강보험료의 13.14%다.
      Charge health = inactive(outsidePeriod);
      Charge care = health;
      if (input.health() && !outsidePeriod) {
        var healthRate = applied(rules, HEALTH, dates);
        health = charge(clamp(input.taxableAmount(), healthRate), healthRate);
        if (types.contains(LONG_TERM_CARE)) {
          care = charge(health.amount(), applied(rules, LONG_TERM_CARE, dates));
        }
      }
      if (types.contains(HEALTH)) charges.put(HEALTH, health);
      if (types.contains(LONG_TERM_CARE)) charges.put(LONG_TERM_CARE, care);
    }
    if (types.contains(EMPLOYMENT)) {
      charges.put(EMPLOYMENT, input.employment() && !outsidePeriod
          ? charge(input.taxableAmount(), applied(rules, EMPLOYMENT, dates)) : inactive(outsidePeriod));
    }
    return new Result(charges, pensionBase, dates);
  }

  /** 지급일에 적용된 보험 요율을 계산 근거의 시작일과 함께 기록한다. */
  private InsuranceRate applied(RuleSnapshot rules, InsuranceType type, Map<InsuranceType, LocalDate> dates) {
    InsuranceRate rate = rules.insuranceRates().get(type);
    if (rate == null) throw new MissingRuleException(type.label() + " 요율");
    dates.put(type, rate.startDate());
    return rate;
  }

  private long clamp(long base, InsuranceRate rate) {
    if (rate.baseMin() != null) base = Math.max(base, rate.baseMin());
    if (rate.baseMax() != null) base = Math.min(base, rate.baseMax());
    return base;
  }

  /** 백분율로 산출한 금액에서 원 미만과 10원 미만을 차례로 버린다. */
  private Charge charge(long base, InsuranceRate rate) {
    long amount = MoneyMath.tens(MoneyMath.won(BigDecimal.valueOf(base).multiply(rate.employeeRate().movePointLeft(2))));
    return new Charge(amount, MoneyMath.amount(base) + " × " + rate.employeeRate().stripTrailingZeros().toPlainString()
        + "% = " + MoneyMath.amount(amount));
  }

  private Charge inactive(boolean outsidePeriod) {
    return new Charge(0, outsidePeriod ? "정산 기간 자격 없음" : "미가입");
  }
}

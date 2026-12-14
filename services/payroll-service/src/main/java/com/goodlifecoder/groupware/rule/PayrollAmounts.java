package com.goodlifecoder.groupware.rule;

import static com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceType.*;

import com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 3-5 미리보기와 GP-37 정산이 공유하는 지급액·과세 기준·법정 공제 계산. */
public final class PayrollAmounts {
  private static final Map<String, InsuranceType> INSURANCE_CODES = Map.of(
      "NATIONAL_PENSION", NATIONAL_PENSION, "HEALTH_INSURANCE", HEALTH,
      "LONG_TERM_CARE", LONG_TERM_CARE, "EMPLOYMENT_INSURANCE", EMPLOYMENT);
  private static final BigDecimal MONTHLY_ORDINARY_HOURS = BigDecimal.valueOf(209);

  private PayrollAmounts() {}

  public record Element(String code, String calcType, boolean taxable, boolean system, Long nontaxLimit,
      Long defaultAmount, BigDecimal rate, Long personalAmount) {}
  public record Pay(String mode, long baseAmount) {}
  public record Hours(BigDecimal work, BigDecimal overtime, BigDecimal night, BigDecimal holiday) {}
  public record Amount(long value, String detail) {}
  public record Benefits(boolean pension, boolean health, boolean employment, LocalDate acquired, LocalDate lost,
      LocalDate from, LocalDate to, int family, int children, int ratio) {}

  /** 근태 미리보기는 빈 시간을 전달한다. 정산은 실제 시간을 넣고 MANUAL 시작값을 0으로 한다. */
  public static Amount payment(Element item, Pay pay, Hours hours, boolean preview) {
    long base = "ANNUAL".equals(pay.mode()) ? pay.baseAmount() / 12
        : "HOURLY".equals(pay.mode()) ? 0 : pay.baseAmount();
    Amount result;
    if (item.personalAmount() != null) {
      result = new Amount(item.personalAmount(), "개인 추가 " + MoneyMath.amount(item.personalAmount()));
    } else if ("BASE_PAY".equals(item.code()) && !"HOURLY".equals(pay.mode())) {
      result = new Amount(base, "ANNUAL".equals(pay.mode())
          ? "연봉 ÷ 12, 원 미만 버림 = " + MoneyMath.amount(base) : "월급 " + MoneyMath.amount(base));
    } else if ("ORDINARY_HOURLY_X_RATE".equals(item.calcType())) {
      BigDecimal time = switch (item.code()) {
        case "OVERTIME" -> hours.overtime();
        case "NIGHT" -> hours.night();
        case "HOLIDAY" -> hours.holiday();
        default -> null;
      };
      boolean known = List.of("OVERTIME", "NIGHT", "HOLIDAY").contains(item.code());
      result = known ? hourly(pay, base, time, item.rate() == null ? BigDecimal.ZERO : item.rate(), true)
          : new Amount(0, "시간 기준 없음");
    } else if ("HOURLY_X_HOURS".equals(item.calcType()) || "BASE_PAY".equals(item.code())) {
      result = hourly(pay, base, hours.work(), BigDecimal.ONE, false);
    } else if ("PERCENT".equals(item.calcType())) {
      var rate = item.rate() == null ? BigDecimal.ZERO : item.rate();
      long value = MoneyMath.won(BigDecimal.valueOf(base).multiply(rate.movePointLeft(2)));
      result = new Amount(value, MoneyMath.amount(base) + " × " + decimal(rate) + "% = " + MoneyMath.amount(value));
    } else {
      result = fixed(item, preview);
    }

    if (item.taxable()) return result;
    long taxed = taxable(item, result.value());
    return new Amount(result.value(), result.detail() + " (비과세 " + MoneyMath.amount(result.value() - taxed)
        + ", 과세 " + MoneyMath.amount(taxed) + ")");
  }

  /** 월급 환산액은 209시간으로 나눈 원 단위 통상시급을 사용한다. 시급제는 배정 시급을 사용한다. */
  private static Amount hourly(Pay pay, long monthly, BigDecimal hours, BigDecimal multiplier, boolean ordinary) {
    if (hours == null || hours.signum() == 0) return new Amount(0, "근태 필요, 0시간 기준");
    long rate = "HOURLY".equals(pay.mode()) ? pay.baseAmount()
        : BigDecimal.valueOf(monthly).divide(MONTHLY_ORDINARY_HOURS, 0, RoundingMode.DOWN).longValueExact();
    long value = MoneyMath.won(BigDecimal.valueOf(rate).multiply(multiplier).multiply(hours));
    String description = (ordinary ? "통상시급 " : "시급 ") + MoneyMath.amount(rate)
        + (ordinary ? " × " + decimal(multiplier) : "") + " × " + decimal(hours) + "h";
    return new Amount(value, description);
  }

  public static long taxable(Element item, long finalAmount) {
    return item.taxable() ? finalAmount : Math.max(0, finalAmount - amount(item.nontaxLimit()));
  }

  public static boolean isIncomeTax(Element element) {
    return element.system() && ("INCOME_TAX".equals(element.code()) || "LOCAL_INCOME_TAX".equals(element.code()));
  }

  /** 선택된 기본 공제만 계산한다. 장기요양에 필요한 건강보험료는 보험 계산기가 내부에서 구한다. */
  public static Map<String, Amount> statutory(List<Element> deductions, Benefits profile, long taxable, RuleSnapshot rules) {
    var types = EnumSet.noneOf(InsuranceType.class);
    for (var element : deductions) {
      if (element.system() && INSURANCE_CODES.containsKey(element.code())) {
        types.add(INSURANCE_CODES.get(element.code()));
      }
    }
    var insurance = new InsuranceCalculator().calculate(new InsuranceCalculator.Input(taxable,
        profile.pension(), profile.health(), profile.employment(), profile.acquired(), profile.lost(),
        profile.from(), profile.to()), rules, types);
    var result = new HashMap<String, Amount>();
    INSURANCE_CODES.forEach((code, type) -> {
      var charge = insurance.charges().get(type);
      if (charge != null) result.put(code, new Amount(charge.amount(), charge.calcDetail()));
    });
    if (deductions.stream().anyMatch(PayrollAmounts::isIncomeTax)) {
      var tax = new WithholdingCalculator().calculate(new WithholdingCalculator.Input(
          taxable, profile.family(), profile.children(), profile.ratio()), rules);
      result.put("INCOME_TAX", new Amount(tax.incomeTax(), tax.incomeTaxDetail()));
      result.put("LOCAL_INCOME_TAX", new Amount(tax.localIncomeTax(), tax.localIncomeTaxDetail()));
    }
    return result;
  }

  public static Amount fixed(Element item, boolean preview) {
    if (item.personalAmount() != null) {
      return new Amount(item.personalAmount(), "개인 추가 " + MoneyMath.amount(item.personalAmount()));
    }
    if (!preview && "MANUAL".equals(item.calcType())) return new Amount(0, "직접 입력 대상");
    long value = amount(item.defaultAmount());
    return new Amount(value, "체계 기본 금액 " + MoneyMath.amount(value));
  }

  private static long amount(Long value) { return value == null ? 0 : value; }
  private static String decimal(BigDecimal amount) { return amount.stripTrailingZeros().toPlainString(); }
}

package com.goodlifecoder.groupware.rule;

import static com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceType.*;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.goodlifecoder.groupware.assignment.AssignmentPreviewQuery;
import com.goodlifecoder.groupware.assignment.AssignmentPreviewQuery.Line;
import com.goodlifecoder.groupware.assignment.AssignmentRequest;
import com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 폼과 테넌트 급여 체계를 급여 예상 응답으로 바꾼다. 직원 조회·배정 변경 없이 공통 계산기를 사용한다. */
@Service
public class PayrollPreviewService {
  private static final Map<String, InsuranceType> INSURANCE_CODES = Map.of(
      "NATIONAL_PENSION", NATIONAL_PENSION, "HEALTH_INSURANCE", HEALTH,
      "LONG_TERM_CARE", LONG_TERM_CARE, "EMPLOYMENT_INSURANCE", EMPLOYMENT);
  private final AssignmentPreviewQuery assignments;
  private final RuleRepository repository;
  private final WithholdingCalculator withholding = new WithholdingCalculator();
  private final InsuranceCalculator insurance = new InsuranceCalculator();

  public PayrollPreviewService(AssignmentPreviewQuery assignments, RuleRepository repository) {
    this.assignments = assignments;
    this.repository = repository;
  }

  /** 체계·항목·공통 기준을 같은 읽기 트랜잭션에서 결합하여 지급, 공제, 실수령액을 반환한다. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Preview calculate(UUID tenant, Request request) {
    var setup = assignments.load(tenant, request.assignment());
    YearMonth month = request.payMonth() == null ? YearMonth.now(RuleReadService.SEOUL) : request.payMonth();
    String payday = setup.payDayRule();
    LocalDate payDate = (payday.startsWith("NEXT_MONTH_") ? month.plusMonths(1) : month)
        .atDay(Integer.parseInt(payday.substring(payday.lastIndexOf('_') + 1)));
    long base = switch (request.inputMode()) {
      case "ANNUAL" -> request.baseAmount().longValueExact() / 12;
      case "HOURLY" -> 0;
      default -> request.baseAmount().longValueExact();
    };

    // 1) 지급을 먼저 계산하고 비과세 한도를 공제해 과세급여를 합산한다.
    var payments = new ArrayList<Payment>();
    var deductions = new ArrayList<Line>();
    long taxable = 0;
    long totalPayment = 0;
    for (var line : setup.lines()) {
      if ("DEDUCTION".equals(line.element().kind())) {
        deductions.add(line);
        continue;
      }
      Payment payment = payment(line, base, request.inputMode());
      totalPayment = Math.addExact(totalPayment, payment.amount());
      Long limit = line.element().nontaxLimit();
      taxable = Math.addExact(taxable,
          payment.taxable() ? payment.amount() : Math.max(0, payment.amount() - (limit == null ? 0 : limit)));
      payments.add(payment);
    }

    // 2) 체계에 들어 있는 기본 공제만 기준을 적용한다. 장기요양의 건강보험료는 내부 산정에만 쓸 수 있다.
    var insuranceTypes = EnumSet.noneOf(InsuranceType.class);
    boolean includeTax = false;
    for (var line : deductions) {
      if (!line.element().system()) continue;
      String code = line.element().code();
      var type = INSURANCE_CODES.get(code);
      if (type != null) insuranceTypes.add(type);
      if ("INCOME_TAX".equals(code) || "LOCAL_INCOME_TAX".equals(code)) includeTax = true;
    }
    RuleSnapshot rules = repository.snapshot(payDate, includeTax);
    var tax = includeTax ? withholding.calculate(new WithholdingCalculator.Input(
        taxable, request.taxFamilyCount(), request.taxChildCount(), request.withholdingRate()), rules) : null;
    LocalDate periodStart = month.atDay(setup.periodStartDay());
    LocalDate periodEnd = periodStart.plusMonths(1).minusDays(1);
    var charges = insurance.calculate(new InsuranceCalculator.Input(taxable,
        RuleReadService.enabled(request.pension()), RuleReadService.enabled(request.health()),
        RuleReadService.enabled(request.employment()), request.insuranceAcquiredDate(),
        request.insuranceLostDate(), periodStart, periodEnd), rules, insuranceTypes);

    // 3) 선택된 항목만 화면에 돌려주고 지급과 공제를 원 단위로 합산한다.
    var results = deductions.stream().map(line -> deduction(line, tax, charges)).toList();
    long totalDeduction = results.stream().mapToLong(Deduction::amount).reduce(0, Math::addExact);
    return new Preview(month, payDate, payments, results, totalPayment, totalDeduction,
        totalPayment - totalDeduction, taxable);
  }

  /** 기본급과 수당의 계산 방식에서 원 미만을 버리고 항목별 화면 표시를 만든다. */
  private Payment payment(Line line, long base, String inputMode) {
    var item = line.element();
    long total;
    String detail;
    if (line.personalAmount() != null) {
      total = line.personalAmount();
      detail = "개인 추가 " + MoneyMath.amount(total);
    } else if ("BASE_PAY".equals(item.code())) {
      total = base;
      detail = switch (inputMode) {
        case "HOURLY" -> "근태 필요, 0시간 기준";
        case "ANNUAL" -> "연봉 ÷ 12, 원 미만 버림 = " + MoneyMath.amount(total);
        default -> "월급 " + MoneyMath.amount(total);
      };
    } else if ("HOURLY_X_HOURS".equals(item.calcType()) || "ORDINARY_HOURLY_X_RATE".equals(item.calcType())) {
      total = 0;
      detail = "근태 필요, 0시간 기준";
    } else if ("PERCENT".equals(item.calcType())) {
      var rate = item.rate() == null ? BigDecimal.ZERO : item.rate();
      total = MoneyMath.won(BigDecimal.valueOf(base).multiply(rate.movePointLeft(2)));
      detail = MoneyMath.amount(base) + " × " + rate.stripTrailingZeros().toPlainString() + "% = " + MoneyMath.amount(total);
    } else {
      total = defaultAmount(item.defaultAmount());
      detail = "체계 기본 금액 " + MoneyMath.amount(total);
    }
    if (!item.taxable()) {
      long limit = defaultAmount(item.nontaxLimit());
      detail += " (비과세 " + MoneyMath.amount(Math.min(total, limit))
          + ", 과세 " + MoneyMath.amount(Math.max(0, total - limit)) + ")";
    }
    return new Payment(item.id(), item.name(), total, item.taxable(), detail);
  }

  /** 6개 법정 공제는 기본(system) 코드로 식별한다. 다른 공제는 체계 기본 금액으로 표시한다. */
  private Deduction deduction(Line line, WithholdingCalculator.Result tax, InsuranceCalculator.Result insurance) {
    var element = line.element();
    if (element.system()) {
      if ("INCOME_TAX".equals(element.code())) {
        return new Deduction(element.id(), element.name(), tax.incomeTax(), tax.incomeTaxDetail());
      }
      if ("LOCAL_INCOME_TAX".equals(element.code())) {
        return new Deduction(element.id(), element.name(), tax.localIncomeTax(), tax.localIncomeTaxDetail());
      }
      var type = INSURANCE_CODES.get(element.code());
      if (type != null) {
        var charge = insurance.charges().get(type);
        return new Deduction(element.id(), element.name(), charge.amount(), charge.calcDetail());
      }
    }
    long amount = defaultAmount(element.defaultAmount());
    return new Deduction(element.id(), element.name(), amount, "체계 기본 금액 " + MoneyMath.amount(amount));
  }

  private static long defaultAmount(Long value) {
    return value == null ? 0 : value;
  }

  /** 직원 저장과 같은 폼을 받되 미리보기에서는 직원 ID나 현재 배정을 읽지 않는다. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Request(Long structureId, String inputMode, BigDecimal baseAmount, LocalDate startDate,
      Integer taxFamilyCount, Integer taxChildCount, Integer withholdingRate, Boolean pension, Boolean health,
      Boolean employment, LocalDate insuranceAcquiredDate, LocalDate insuranceLostDate,
      List<AssignmentRequest.Item> items, String remark, Integer version, YearMonth payMonth) {
    AssignmentRequest assignment() {
      return new AssignmentRequest(structureId, inputMode, baseAmount, startDate, taxFamilyCount, taxChildCount,
          withholdingRate, pension, health, employment, insuranceAcquiredDate, insuranceLostDate, items, remark, version);
    }
  }

  public record Payment(long elementId, String name, long amount, boolean taxable, String calcDetail) {}
  public record Deduction(long elementId, String name, long amount, String calcDetail) {}
  public record Preview(YearMonth payMonth, LocalDate payDate, List<Payment> payments, List<Deduction> deductions,
      long totalPayment, long totalDeduction, long netPay, long taxableAmount) {}
}

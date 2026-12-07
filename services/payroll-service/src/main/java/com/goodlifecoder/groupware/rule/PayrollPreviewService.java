package com.goodlifecoder.groupware.rule;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.goodlifecoder.groupware.assignment.AssignmentPreviewQuery;
import com.goodlifecoder.groupware.assignment.AssignmentPreviewQuery.Line;
import com.goodlifecoder.groupware.assignment.AssignmentRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 폼과 테넌트 급여 체계를 급여 예상 응답으로 바꾼다. 직원 조회·배정 변경 없이 공통 계산기를 사용한다. */
@Service
public class PayrollPreviewService {
  private final AssignmentPreviewQuery assignments;
  private final RuleRepository repository;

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
    var pay = new PayrollAmounts.Pay(request.inputMode(), request.baseAmount().longValueExact());
    var payments = new ArrayList<Payment>();
    var deductions = new ArrayList<Line>();
    long taxable = 0;
    long totalPayment = 0;
    // 1) 실제 정산과 같은 지급·과세 계산에 0시간을 사용한다.
    for (var line : setup.lines()) {
      if ("DEDUCTION".equals(line.element().kind())) {
        deductions.add(line);
        continue;
      }
      var item = element(line);
      var payment = fixedPayment(item, pay);
      totalPayment = Math.addExact(totalPayment, payment.value());
      taxable = Math.addExact(taxable, PayrollAmounts.taxable(item, payment.value()));
      payments.add(new Payment(line.element().id(), line.element().name(), payment.value(), item.taxable(), payment.detail()));
    }
    // 2) 체계에 연결된 법정 공제만 지급일 기준으로 계산한다.
    var rules = deductions.stream().map(this::element).toList();
    LocalDate periodStart = month.atDay(setup.periodStartDay());
    var contributions = PayrollAmounts.statutory(rules, new PayrollAmounts.Benefits(
        RuleReadService.enabled(request.pension()), RuleReadService.enabled(request.health()),
        RuleReadService.enabled(request.employment()), request.insuranceAcquiredDate(), request.insuranceLostDate(),
        periodStart, periodStart.plusMonths(1).minusDays(1), request.taxFamilyCount(), request.taxChildCount(),
        request.withholdingRate()), taxable, repository.snapshot(payDate, rules.stream().anyMatch(PayrollAmounts::isIncomeTax)));
    var results = deductions.stream().map(line -> {
      var item = element(line);
      var amount = item.system() ? contributions.get(item.code()) : null;
      if (amount == null) amount = PayrollAmounts.fixed(item, true);
      return new Deduction(line.element().id(), line.element().name(), amount.value(), amount.detail());
    }).toList();
    long totalDeduction = results.stream().mapToLong(Deduction::amount).reduce(0, Math::addExact);
    return new Preview(month, payDate, payments, results, totalPayment, totalDeduction,
        totalPayment - totalDeduction, taxable);
  }

  /** 미리보기와 추가 급여의 기준 월급여 추정이 같은 0시간 지급 계산을 사용한다. */
  public static PayrollAmounts.Amount fixedPayment(PayrollAmounts.Element item, PayrollAmounts.Pay pay) {
    return PayrollAmounts.payment(item, pay, new PayrollAmounts.Hours(null, null, null, null), true);
  }

  /** 체계·개인 항목 설정을 공통 계산기에 전달한다. */
  private PayrollAmounts.Element element(Line line) {
    var item = line.element();
    return new PayrollAmounts.Element(item.code(), item.calcType(), item.taxable(), item.system(),
        item.nontaxLimit(), item.defaultAmount(), item.rate(), line.personalAmount());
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

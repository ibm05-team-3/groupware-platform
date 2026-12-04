package com.goodlifecoder.groupware.run;

import static com.goodlifecoder.groupware.run.RunData.*;

import com.goodlifecoder.groupware.rule.PayrollAmounts;
import com.goodlifecoder.groupware.rule.PayrollAmounts.Amount;
import com.goodlifecoder.groupware.rule.RuleRepository;
import com.goodlifecoder.groupware.rule.RuleSnapshot;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** 정산 마스터가 잠긴 트랜잭션에서 GP-36 계산기를 실행하고 줄·항목 금액을 반영한다. */
@Component
class RunCalculation {
  private static final long MAX_MONEY = 999_999_999_999_999L;
  private final RunRepository repository;
  private final RuleRepository rules;

  RunCalculation(RunRepository repository, RuleRepository rules) {
    this.repository = repository;
    this.rules = rules;
  }

  /** 전체 재계산은 현재 배정·사용 중 항목으로 다시 구성하고 필요 시 수기 금액을 오버레이한다. */
  void calculate(UUID tenant, Run run, boolean keepEdited) {
    Basis basis = basis(tenant, run);
    var items = repository.items(tenant, run.id());
    for (var line : repository.lines(tenant, run.id())) {
      List<Item> previous = items.getOrDefault(line.id(), List.of());
      if (!line.included()) {
        previous.forEach(item -> repository.deleteItem(tenant, item));
        repository.updateAmounts(tenant, run.id(), line, 0, 0, null);
        continue;
      }
      if (line.assignmentId() == null) throw RunProblem.invalid("assignmentId", "ASSIGNMENT_REQUIRED");
      var profile = repository.payForm(tenant, line.assignmentId());
      var pay = new PayrollAmounts.Pay(profile.mode(), profile.base());
      var a = line.attendance();
      var hours = new PayrollAmounts.Hours(a.workHours(), a.overtimeHours(), a.nightHours(), a.holidayHours());
      var old = new LinkedHashMap<Long, Item>();
      previous.forEach(item -> old.put(item.element().id(), item));

      // 1) 지급의 수기값을 먼저 적용한다. 법정공제의 기준은 최종 과세 지급액이다.
      var payments = new ArrayList<Item>();
      var deductions = new LinkedHashMap<Element, Item>();
      for (var element : repository.elements(tenant, line.assignmentId())) {
        Item prior = old.remove(element.id());
        if (element.payment()) {
          payments.add(calculated(line, element, prior,
              PayrollAmounts.payment(calcElement(element), pay, hours, false), keepEdited));
        } else {
          deductions.put(element, prior);
        }
      }
      var legal = statutory(deductions.keySet().stream().toList(), profile, payments, basis);
      var result = new ArrayList<>(payments);
      for (var entry : deductions.entrySet()) {
        var element = entry.getKey();
        Amount amount = element.system() ? legal.get(element.code()) : null;
        if (amount == null) amount = PayrollAmounts.fixed(calcElement(element), false);
        result.add(calculated(line, element, entry.getValue(), amount, keepEdited));
      }

      // 2) 전 직원이 성공할 때만 트랜잭션이 끝난다. 제외 줄과 사라진 셀은 물리 삭제한다.
      old.values().forEach(item -> repository.deleteItem(tenant, item));
      result.forEach(item -> repository.saveItem(tenant, item));
      updateTotals(tenant, run, line, result, basis);
    }
  }

  /** 검토 중에는 기존 지급·일반 공제 스냅샷을 유지하고, 손대지 않은 법정 공제만 다시 구한다. */
  void review(UUID tenant, Run run, Line line, List<Item> items, Basis basis) {
    var profile = repository.payForm(tenant, line.assignmentId());
    var pending = items.stream().filter(item -> !item.element().payment() && !item.edited())
        .map(Item::element).toList();
    var payments = items.stream().filter(item -> item.element().payment()).toList();
    var legal = statutory(pending, profile, payments, basis);
    var result = new ArrayList<Item>();
    for (var item : items) {
      var element = item.element();
      var value = !element.payment() && element.system() && !item.edited() ? legal.get(element.code()) : null;
      var saved = value == null ? item : calculated(line, element, item, value, false);
      repository.saveItem(tenant, saved);
      result.add(saved);
    }
    updateTotals(tenant, run, line, result, basis);
  }

  /** 직전 확정 정산을 한 번 읽어 전체 줄이 동일한 비교 기준을 쓰게 한다. */
  Basis basis(UUID tenant, Run run) {
    return new Basis(run, repository.previousLines(tenant, run.month()));
  }

  private Map<String, Amount> statutory(List<Element> deductions, PayForm profile, List<Item> payments, Basis basis) {
    if (deductions.stream().noneMatch(Element::system)) return Map.of();
    long taxable = payments.stream().mapToLong(item -> PayrollAmounts.taxable(calcElement(item.element()), item.amount()))
        .reduce(0, Math::addExact);
    var elements = deductions.stream().map(this::calcElement).toList();
    boolean tax = elements.stream().anyMatch(PayrollAmounts::isIncomeTax);
    return PayrollAmounts.statutory(elements, new PayrollAmounts.Benefits(profile.pension(), profile.health(),
        profile.employment(), profile.acquired(), profile.lost(), basis.run.from(), basis.run.to(),
        profile.family(), profile.children(), profile.ratio()), taxable, basis.snapshot(tax));
  }

  private PayrollAmounts.Element calcElement(Element e) {
    return new PayrollAmounts.Element(e.code(), e.calcType(), e.taxable(), e.system(), e.nontaxLimit(),
        e.defaultAmount(), e.rate(), e.personalAmount());
  }

  private Item calculated(Line line, Element element, Item prior, Amount amount, boolean keepEdited) {
    boolean edited = keepEdited && prior != null && prior.edited();
    long value = edited ? prior.amount() : amount.value();
    return new Item(prior == null ? 0 : prior.id(), line.id(), element, money(amount.value()), money(value),
        RunValidation.truncate(amount.detail(), 255), edited, edited ? prior.reason() : null,
        edited ? prior.editedBy() : null, prior == null ? 0 : prior.version());
  }

  private void updateTotals(UUID tenant, Run run, Line line, List<Item> items, Basis basis) {
    long pay = money(items.stream().filter(i -> i.element().payment()).mapToLong(Item::amount).reduce(0, Math::addExact));
    long deduction = money(items.stream().filter(i -> !i.element().payment()).mapToLong(Item::amount).reduce(0, Math::addExact));
    repository.updateAmounts(tenant, run.id(), line, pay, deduction, change(pay - deduction, basis.previous.get(line.employeeId())));
  }

  /** 직전 실지급이 없거나 0이면 변동률 비교를 하지 않는다. */
  static BigDecimal change(long net, Long previous) {
    if (previous == null || previous == 0) return null;
    var change = BigDecimal.valueOf(net).subtract(BigDecimal.valueOf(previous)).movePointRight(2)
        .divide(BigDecimal.valueOf(previous), 2, RoundingMode.HALF_UP);
    if (change.abs().compareTo(new BigDecimal("99999.99")) > 0) {
      throw RunProblem.invalid("changeRate", "INVALID_VALUE");
    }
    return change;
  }

  private long money(long amount) {
    if (amount < 0 || amount > MAX_MONEY) throw RunProblem.invalid("amount", "INVALID_VALUE");
    return amount;
  }

  /** 같은 정산 작업 안에서 공통 기준 스냅샷을 재사용한다. */
  final class Basis {
    private final Run run;
    private final Map<Long, Long> previous;
    private RuleSnapshot snapshot;

    private Basis(Run run, Map<Long, Long> previous) {
      this.run = run;
      this.previous = previous;
    }

    private RuleSnapshot snapshot(boolean tax) {
      if (snapshot == null) snapshot = rules.snapshot(run.payDate(), tax);
      else if (tax && snapshot.taxTable() == null) {
        var taxTable = rules.snapshot(run.payDate(), true).taxTable();
        snapshot = new RuleSnapshot(taxTable, snapshot.insuranceRates());
      }
      return snapshot;
    }
  }
}

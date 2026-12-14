package com.goodlifecoder.groupware.rule;

import static com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceType.*;

import com.goodlifecoder.groupware.rule.RuleSnapshot.ChildDeduction;
import com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceRate;
import com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceType;
import com.goodlifecoder.groupware.rule.RuleSnapshot.TaxRow;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 화면 조회와 원천징수 미리보기에서 공통 기준 DB를 읽고 순수 계산기를 호출한다. */
@Service
public class RuleReadService {
  static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private final RuleRepository repository;
  private final WithholdingCalculator withholding = new WithholdingCalculator();
  private final InsuranceCalculator insurance = new InsuranceCalculator();

  public RuleReadService(RuleRepository repository) {
    this.repository = repository;
  }

  /** 지정 또는 최신 시행분의 요청 급여 구간과 같은 시행일의 초과 계산식 설명을 반환한다. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public TaxTableView taxTable(LocalDate date, Integer from, Integer to) {
    if (from != null && from < 0) fail("salaryFrom");
    if (to != null && (to < 0 || (from != null && to < from))) fail("salaryTo");
    LocalDate effective = date == null ? repository.latestTaxDate(null) : date;
    if (!effective.equals(repository.latestTaxDate(effective))) throw new MissingRuleException("간이세액표 시행분");
    return new TaxTableView(effective, repository.taxRows(effective, from, to), TaxBracketFormulas.describe(effective));
  }

  /** 등록된 시행일별 행 수를 화면의 버전 선택에 전달한다. */
  public Content<RuleRepository.TaxVersion> versions() {
    return new Content<>(repository.versions());
  }

  /** 지급 기준 자녀 공제의 1명, 2명, 추가 자녀 공제 값을 반환한다. */
  public ChildDeduction childDeductions(LocalDate date) {
    return repository.childDeductions(date);
  }

  /** 서울 기준 올해 또는 요청 연도와 지급 기간이 겹치는 보험 행을 모두 반환한다. */
  public Content<InsuranceRate> insuranceRates(Integer year) {
    if (year != null && (year < 1 || year > 9999)) fail("year");
    return new Content<>(repository.insuranceRates(year == null ? YearMonth.now(SEOUL).getYear() : year));
  }

  /** 사용자 입력의 과세급여와 지급일 → 스냅샷 → 세금·보험·근거 응답. 계산 결과를 저장하지 않는다. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public WithholdingView preview(WithholdingRequest request) {
    validate(request);
    var rules = repository.snapshot(request.payDate(), true);
    var tax = withholding.calculate(new WithholdingCalculator.Input(request.taxableAmount(), request.taxFamilyCount(),
        request.taxChildCount(), request.withholdingRate()), rules);
    var month = YearMonth.from(request.payDate());
    var charges = insurance.calculate(new InsuranceCalculator.Input(request.taxableAmount(),
        enabled(request.pension()), enabled(request.health()), enabled(request.employment()),
        null, null, month.atDay(1), month.atEndOfMonth()), rules);
    var pension = charges.charges().get(NATIONAL_PENSION);
    var health = charges.charges().get(HEALTH);
    var care = charges.charges().get(LONG_TERM_CARE);
    var employment = charges.charges().get(EMPLOYMENT);
    return new WithholdingView(tax.incomeTax(), tax.localIncomeTax(), pension.amount(), health.amount(), care.amount(),
        employment.amount(), new CalculationDetail(tax.incomeTaxDetail(), tax.localIncomeTaxDetail(),
        pension.calcDetail(), health.calcDetail(), care.calcDetail(), employment.calcDetail()),
        new Basis(rules.taxTable().effectiveDate(), tax.childDeduction(), charges.pensionBase(), charges.rateStartDates()));
  }

  /** API 입력 오류는 DTO 필드에 붙이고 지급일·금액이 유효할 때만 기준표를 읽는다. */
  private void validate(WithholdingRequest request) {
    var errors = new ArrayList<RuleProblem.FieldError>();
    if (request.taxableAmount() == null) errors.add(new RuleProblem.FieldError("taxableAmount", "REQUIRED"));
    else if (request.taxableAmount() < 0) errors.add(new RuleProblem.FieldError("taxableAmount", "INVALID_VALUE"));
    if (request.taxFamilyCount() == null) errors.add(new RuleProblem.FieldError("taxFamilyCount", "REQUIRED"));
    else if (request.taxFamilyCount() < 1) errors.add(new RuleProblem.FieldError("taxFamilyCount", "INVALID_VALUE"));
    if (request.taxChildCount() == null) errors.add(new RuleProblem.FieldError("taxChildCount", "REQUIRED"));
    else if (request.taxChildCount() < 0
        || (request.taxFamilyCount() != null && request.taxChildCount() >= request.taxFamilyCount())) {
      errors.add(new RuleProblem.FieldError("taxChildCount", "INVALID_VALUE"));
    }
    if (request.withholdingRate() == null) errors.add(new RuleProblem.FieldError("withholdingRate", "REQUIRED"));
    else if (!Set.of(80, 100, 120).contains(request.withholdingRate())) {
      errors.add(new RuleProblem.FieldError("withholdingRate", "INVALID_VALUE"));
    }
    if (request.payDate() == null) errors.add(new RuleProblem.FieldError("payDate", "REQUIRED"));
    if (!errors.isEmpty()) throw RuleProblem.invalid(errors);
  }

  static boolean enabled(Boolean flag) {
    return !Boolean.FALSE.equals(flag);
  }

  private void fail(String field) {
    throw RuleProblem.invalid(List.of(new RuleProblem.FieldError(field, "INVALID_VALUE")));
  }

  public record Content<T>(List<T> content) {}
  public record TaxTableView(LocalDate effectiveDate, List<TaxRow> content, List<String> formulas) {}
  public record WithholdingRequest(Long taxableAmount, Integer taxFamilyCount, Integer taxChildCount,
      Integer withholdingRate, LocalDate payDate, Boolean pension, Boolean health, Boolean employment) {}
  public record WithholdingView(long incomeTax, long localIncomeTax, long nationalPension, long health,
      long longTermCare, long employment, CalculationDetail calcDetail, Basis basis) {}
  public record CalculationDetail(String incomeTax, String localIncomeTax, String nationalPension,
      String health, String longTermCare, String employment) {}
  public record Basis(LocalDate taxTableEffectiveDate, long childDeduction, long pensionBase,
      Map<InsuranceType, LocalDate> rateStartDates) {}
}

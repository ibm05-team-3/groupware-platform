package com.goodlifecoder.groupware.rule;

import com.goodlifecoder.groupware.security.TenantContext;
import java.time.LocalDate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** 공통 기준 조회와 미리보기를 급여 규칙 서비스로 연결한다. 고객사와 본사가 같은 주소를 쓴다. */
@RestController
@RequestMapping("/payroll")
public class RuleController {
  private final RuleReadService service;
  private final PayrollPreviewService payrollPreview;

  public RuleController(RuleReadService service, PayrollPreviewService payrollPreview) {
    this.service = service;
    this.payrollPreview = payrollPreview;
  }

  /** GET /payroll-service/payroll/tax-tables, payroll:getTaxTables. 시행일·천원 범위 → 200 행과 초과식, 400 검증/기준 누락 및 401/403. */
  @GetMapping("/tax-tables")
  @PreAuthorize("@perm.has('payroll:getTaxTables')")
  public RuleReadService.TaxTableView taxTable(@RequestParam(required = false) LocalDate effectiveDate,
      @RequestParam(required = false) Integer salaryFrom, @RequestParam(required = false) Integer salaryTo) {
    return service.taxTable(effectiveDate, salaryFrom, salaryTo);
  }

  /** GET /payroll-service/payroll/tax-tables/versions, payroll:getTaxTables. 시행일별 기준표 행 수 200, 401/403. */
  @GetMapping("/tax-tables/versions")
  @PreAuthorize("@perm.has('payroll:getTaxTables')")
  public RuleReadService.Content<RuleRepository.TaxVersion> versions() {
    return service.versions();
  }

  /** GET /payroll-service/payroll/child-deductions, payroll:getTaxTables. 시행일 → 200 자녀 공제, 400 RULE_NOT_FOUND 및 401/403. */
  @GetMapping("/child-deductions")
  @PreAuthorize("@perm.has('payroll:getTaxTables')")
  public RuleSnapshot.ChildDeduction childDeductions(@RequestParam(required = false) LocalDate effectiveDate) {
    return service.childDeductions(effectiveDate);
  }

  /** GET /payroll-service/payroll/insurance-rates, payroll:getTaxTables. 연도 → 200 해당 연도에 시행된 요율, 400 입력 오류 및 401/403. */
  @GetMapping("/insurance-rates")
  @PreAuthorize("@perm.has('payroll:getTaxTables')")
  public RuleReadService.Content<RuleSnapshot.InsuranceRate> insuranceRates(@RequestParam(required = false) Integer year) {
    return service.insuranceRates(year);
  }

  /** POST /payroll-service/payroll/calculations/withholding-preview, payroll:previewCalculation. 과세급여·가족·비율·지급일 → 200 세금·보험과 근거. 400 VALIDATION_FAILED/RULE_NOT_FOUND, 401/403. */
  @PostMapping("/calculations/withholding-preview")
  @PreAuthorize("@perm.has('payroll:previewCalculation')")
  public RuleReadService.WithholdingView withholding(@RequestBody RuleReadService.WithholdingRequest request) {
    return service.preview(request);
  }

  /** POST /payroll-service/payroll/calculations/preview, payroll:previewCalculation. 토큰 회사·배정 폼·귀속월 → 200 지급·공제·예상 실수령. 400 입력·필수 항목·기준 누락, 401/403. */
  @PostMapping("/calculations/preview")
  @PreAuthorize("@perm.has('payroll:previewCalculation')")
  public PayrollPreviewService.Preview payroll(@RequestBody PayrollPreviewService.Request request) {
    return payrollPreview.calculate(TenantContext.current().tenantId(), request);
  }
}

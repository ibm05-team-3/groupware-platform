package com.goodlifecoder.groupware.rule;

import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** 본사 토큰 전용 화면의 공통 기준 변경을 각 서비스에 전달한다. 조회는 고객사와 같은 주소를 쓴다. */
@RestController
@RequestMapping("/platform/payroll")
@PreAuthorize("@perm.has('payroll:manageTaxTables')")
public class RuleAdminController {
  private final RuleAdminService service;

  public RuleAdminController(RuleAdminService service) {
    this.service = service;
  }

  /** POST /payroll-service/platform/payroll/tax-tables, payroll:manageTaxTables. 시행일·UTF-8 CSV → 201 행 수와 경고. 400 INVALID_CSV/VALIDATION_FAILED, 409 TAX_TABLE_EXISTS, 401/403. */
  @PostMapping(path = "/tax-tables", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  public RuleAdminService.UploadResult upload(@RequestParam(required = false) LocalDate effectiveDate,
      @RequestParam MultipartFile file) {
    return service.upload(effectiveDate, file);
  }

  /** POST /payroll-service/platform/payroll/insurance-rates/batch, payroll:manageTaxTables. C/U/D → 한 트랜잭션 → 200 건수. 400 검증·겹침, 404 ID 없음, 409 DUPLICATE_RATE 및 401/403. */
  @PostMapping("/insurance-rates/batch")
  public RuleAdminService.BatchResult saveRates(@RequestBody RuleAdminService.RateBatch body) {
    return service.saveRates(body);
  }
}

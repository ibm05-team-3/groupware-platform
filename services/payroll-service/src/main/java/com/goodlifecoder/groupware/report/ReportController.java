
package com.goodlifecoder.groupware.report;

import com.goodlifecoder.groupware.report.ReportFilters.LedgerQuery;
import com.goodlifecoder.groupware.security.TenantContext;
import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Controller는 토큰 회사와 조회 조건을 건네고 JSON 또는 이력이 남은 엑셀을 응답한다. */
@RestController
@RequestMapping("/payroll/reports")
class ReportController {
  private static final MediaType XLSX =
      MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
  private final ReportService reports;
  private final ReportExport exports;

  ReportController(ReportService reports, ReportExport exports) {
    this.reports = reports;
    this.exports = exports;
  }

  /** GET /payroll-service/payroll/reports/ledger · payroll:getReports. 기간·필터 → 확정 급여대장. 400 조건·한도, 401/403. */
  @GetMapping("/ledger")
  @PreAuthorize("@perm.has('payroll:getReports')")
  public ReportData.Ledger ledger(@RequestParam(required = false) String fromMonth,
      @RequestParam(required = false) String toMonth, @RequestParam(required = false) String runType,
      @RequestParam(required = false) Long departmentId, @RequestParam(required = false) Long employeeId) {
    return reports.ledger(TenantContext.current().tenantId(), ledgerQuery(fromMonth, toMonth, runType, departmentId, employeeId));
  }

  /** GET /payroll-service/payroll/reports/compare · payroll:getReports. 기준월·비교·필터 → 항목 차이와 요약. 400 조건, 401/403. */
  @GetMapping("/compare")
  @PreAuthorize("@perm.has('payroll:getReports')")
  public ReportData.Comparison compare(@RequestParam(required = false) String baseMonth,
      @RequestParam(defaultValue = "PREV_MONTH") String compareTo, @RequestParam(required = false) String runType,
      @RequestParam(required = false) Long departmentId, @RequestParam(required = false) Long employeeId) {
    return reports.compare(TenantContext.current().tenantId(), ReportFilters.month(baseMonth, "baseMonth"), compareTo,
        new ReportFilters(runType, departmentId, employeeId));
  }

  /** GET /payroll-service/payroll/reports/annual · payroll:getReports. 연도·필터 → 월별 실지급과 누계. 400 조건, 401/403. */
  @GetMapping("/annual")
  @PreAuthorize("@perm.has('payroll:getReports')")
  public ReportData.Annual annual(@RequestParam(required = false) Integer year, @RequestParam(required = false) String runType,
      @RequestParam(required = false) Long departmentId, @RequestParam(required = false) Long employeeId) {
    return reports.annual(TenantContext.current().tenantId(), year, new ReportFilters(runType, departmentId, employeeId));
  }

  /** GET /payroll-service/payroll/reports/ledger.xlsx · payroll:exportReports. 장부 조건 → XLSX와 감사 이력. 400 조건·한도, 401/403, 500 저장 실패. */
  @GetMapping("/ledger.xlsx")
  @PreAuthorize("@perm.has('payroll:exportReports')")
  public ResponseEntity<byte[]> export(@RequestParam(required = false) String fromMonth,
      @RequestParam(required = false) String toMonth, @RequestParam(required = false) String runType,
      @RequestParam(required = false) Long departmentId, @RequestParam(required = false) Long employeeId) {
    var user = TenantContext.current();
    var query = ledgerQuery(fromMonth, toMonth, runType, departmentId, employeeId);
    byte[] content = exports.ledger(user.tenantId(), user.userId(), query);
    var filename = "payroll-ledger-" + query.fromMonth() + "-" + query.toMonth() + ".xlsx";
    return ResponseEntity.ok().contentType(XLSX)
        .header(HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
        .body(content);
  }

  private LedgerQuery ledgerQuery(String fromMonth, String toMonth, String type, Long department, Long employee) {
    return new LedgerQuery(ReportFilters.month(fromMonth, "fromMonth"), ReportFilters.month(toMonth, "toMonth"),
        new ReportFilters(type, department, employee));
  }
}

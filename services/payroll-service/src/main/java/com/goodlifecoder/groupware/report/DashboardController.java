
package com.goodlifecoder.groupware.report;

import com.goodlifecoder.groupware.security.TenantContext;
import java.time.YearMonth;
import java.time.ZoneId;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 기본 조회월과 토큰 회사를 대시보드 서비스에 전달한다. */
@RestController
@RequestMapping("/payroll/dashboard")
class DashboardController {
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private final DashboardService service;

  DashboardController(DashboardService service) {
    this.service = service;
  }

  /** GET /payroll-service/payroll/dashboard · payroll:getDashboard. 귀속월 → 200 지표·할 일, 400 월 형식, 401/403. HR 실패는 경고로 표시한다. */
  @GetMapping
  @PreAuthorize("@perm.has('payroll:getDashboard')")
  public DashboardData.Dashboard read(@RequestParam(required = false) String month) {
    var value = month == null ? YearMonth.now(SEOUL) : ReportFilters.month(month, "month");
    return service.read(TenantContext.current().tenantId(), value);
  }
}

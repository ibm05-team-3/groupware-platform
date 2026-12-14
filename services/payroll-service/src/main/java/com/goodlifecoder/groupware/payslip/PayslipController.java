package com.goodlifecoder.groupware.payslip;

import static com.goodlifecoder.groupware.payslip.PayslipData.*;

import com.goodlifecoder.groupware.security.TenantContext;
import java.time.YearMonth;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** 토큰 권한과 회사로 관리자 발급·발송과 직원 자신의 명세서 조회 API를 나눈다. */
@RestController
@RequestMapping("/payroll")
public class PayslipController {
  private final PayslipService service;
  private final MyPayslipService mine;

  public PayslipController(PayslipService service, MyPayslipService mine) {
    this.service = service;
    this.mine = mine;
  }

  /** POST /payroll-service/payroll/runs/{runId}/payslips · payroll:issuePayslips. 확정 정산 → 200 issued/skipped, 400 필수값, 404, 409 미확정·번호 충돌, 401/403. */
  @PostMapping("/runs/{runId}/payslips")
  @PreAuthorize("@perm.has('payroll:issuePayslips')")
  public Issued issue(@PathVariable long runId) {
    return service.issue(TenantContext.current().tenantId(), runId);
  }

  /** GET /payroll-service/payroll/payslips · payroll:getPayslips. 필터·페이지 → 200 회사 발급 목록, 400 입력, 401/403. */
  @GetMapping("/payslips")
  @PreAuthorize("@perm.has('payroll:getPayslips')")
  public Page list(@RequestParam(required = false) YearMonth payMonth, @RequestParam(required = false) String runType,
      @RequestParam(required = false) Long departmentId, @RequestParam(required = false) String status,
      @RequestParam(required = false) String q, @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return service.list(TenantContext.current().tenantId(), payMonth, runType, departmentId, status, q, page, size);
  }

  /** GET /payroll-service/payroll/payslips/{payslipId} · payroll:getPayslips. 회사 명세서 → 200 본문·발송 기록, 404, 401/403. */
  @GetMapping("/payslips/{payslipId}")
  @PreAuthorize("@perm.has('payroll:getPayslips')")
  public AdminDetail detail(@PathVariable long payslipId) {
    return service.detail(TenantContext.current().tenantId(), payslipId);
  }

  /** POST /payroll-service/payroll/payslips/send · payroll:sendPayslips. ID·APP 채널 → 200 앱 공개, 400 입력, 404 누락 ID, 409 이력 한도, 401/403. */
  @PostMapping("/payslips/send")
  @PreAuthorize("@perm.has('payroll:sendPayslips')")
  public Sent send(@RequestBody Send request) {
    var user = TenantContext.current();
    UUID actor;
    try {
      actor = UUID.fromString(user.userId());
    } catch (IllegalArgumentException | NullPointerException failure) {
      throw new AccessDeniedException("검증된 사용자 식별자가 필요합니다.");
    }
    return service.send(user.tenantId(), actor, request);
  }

  /** GET /payroll-service/payroll/my-payslips · payroll:getMyPayslips. 토큰 연결·연도 → 200 본인 공개 목록, 404 미연결, 401/403/503. */
  @GetMapping("/my-payslips")
  @PreAuthorize("@perm.has('payroll:getMyPayslips')")
  public MyList myList(@RequestParam(required = false) Integer year) {
    var user = TenantContext.current();
    return mine.list(user.tenantId(), user.userId(), year);
  }

  /** GET /payroll-service/payroll/my-payslips/{payslipId} · payroll:getMyPayslips. 본인 공개 명세서 → 최초 열람 기록·200 스냅샷, 404, 401/403/503. */
  @GetMapping("/my-payslips/{payslipId}")
  @PreAuthorize("@perm.has('payroll:getMyPayslips')")
  public Detail myDetail(@PathVariable long payslipId) {
    var user = TenantContext.current();
    return mine.open(user.tenantId(), user.userId(), payslipId);
  }
}

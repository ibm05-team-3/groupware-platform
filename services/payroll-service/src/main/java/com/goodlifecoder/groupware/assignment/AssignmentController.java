package com.goodlifecoder.groupware.assignment;

import com.goodlifecoder.groupware.employee.EmployeeQueryPort.Filter;
import com.goodlifecoder.groupware.security.TenantContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** 직원별 급여 화면 → 토큰 회사와 권한 검사 → 급여 배정 서비스. */
@RestController
@RequestMapping("/payroll/assignments")
public class AssignmentController {
  private final AssignmentService service;
  private final AssignmentWriteService writes;

  public AssignmentController(AssignmentService service, AssignmentWriteService writes) {
    this.service = service;
    this.writes = writes;
  }

  /**
   * GET /payroll-service/payroll/assignments, payroll:getAssignments.
   * 직원·급여 필터와 page/size → 현재 배정이 붙은 페이지 200.
   * 400 VALIDATION_FAILED/TOO_MANY_EMPLOYEES, 401/403, 503 SERVICE_UNAVAILABLE.
   */
  @GetMapping
  @PreAuthorize("@perm.has('payroll:getAssignments')")
  public AssignmentView.Page list(@RequestParam(required = false) Long departmentId,
      @RequestParam(required = false) String employmentType, @RequestParam(required = false) String status,
      @RequestParam(required = false) String q, @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return service.list(TenantContext.current().tenantId(), new Filter(departmentId, employmentType, q),
        status, page, size);
  }

  /**
   * GET /payroll-service/payroll/assignments/employees/{employeeId}, payroll:getAssignments.
   * 토큰 회사·직원 ID → 200 HR 직원 및 현재 배정·이력, 404 EMPLOYEE_NOT_FOUND, 401/403/503.
   */
  @GetMapping("/employees/{employeeId}")
  @PreAuthorize("@perm.has('payroll:getAssignments')")
  public AssignmentView.Detail detail(@PathVariable long employeeId) {
    return service.detail(TenantContext.current().tenantId(), employeeId);
  }

  /**
   * PUT /payroll-service/payroll/assignments/employees/{employeeId}, payroll:saveAssignments.
   * 전체 폼·개인 항목 → HR 직원 검사 → 배정 변경 후 200 상세.
   * 400 VALIDATION_FAILED/REQUIRED_ELEMENT_EXCLUDED/START_DATE_BEFORE_CURRENT,
   * 404 EMPLOYEE_NOT_FOUND, 409 VERSION_CONFLICT, 401/403/503.
   */
  @PutMapping("/employees/{employeeId}")
  @PreAuthorize("@perm.has('payroll:saveAssignments')")
  public AssignmentView.Detail save(@PathVariable long employeeId, @RequestBody AssignmentRequest request) {
    return writes.save(TenantContext.current().tenantId(), employeeId, request);
  }

  /**
   * POST /payroll-service/payroll/assignments/bulk, payroll:saveAssignments.
   * 직원 ID들과 공통 배정 값 → HR 일괄 확인 → 전체 저장 후 200 {assigned}.
   * 400 입력·적용일 오류, 404 EMPLOYEE_NOT_FOUND(employeeIds), 409 VERSION_CONFLICT, 401/403/503.
   */
  @PostMapping("/bulk")
  @PreAuthorize("@perm.has('payroll:saveAssignments')")
  public AssignmentView.BulkResult bulk(@RequestBody AssignmentRequest.Bulk request) {
    return writes.bulk(TenantContext.current().tenantId(), request);
  }
}

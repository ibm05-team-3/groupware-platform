package com.goodlifecoder.groupware.run;

import com.goodlifecoder.groupware.security.TenantContext;
import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** 정산 화면 요청을 토큰의 회사·주체로 제한해 대상, 근태, 금액 및 확정 서비스에 전달한다. */
@RestController
@RequestMapping("/payroll/runs")
public class RunController {
  private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
  private final RunService reads;
  private final RunTargets targets;
  private final RunEdits edits;
  private final RunAttendanceImport attendanceImport;

  public RunController(RunService reads, RunTargets targets, RunEdits edits, RunAttendanceImport attendanceImport) {
    this.reads = reads;
    this.targets = targets;
    this.edits = edits;
    this.attendanceImport = attendanceImport;
  }

  /** GET /payroll-service/payroll/runs · payroll:getRuns. 연도·구분·상태·페이지 → 200 목록, 400 잘못된 필터, 401/403. */
  @GetMapping
  @PreAuthorize("@perm.has('payroll:getRuns')")
  public RunData.Page list(@RequestParam(required = false) Integer year, @RequestParam(required = false) String runType,
      @RequestParam(required = false) String status, @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return reads.list(TenantContext.current().tenantId(), year, runType, status, page, size);
  }

  /** POST /payroll-service/payroll/runs · payroll:createRun. 정산 폼 → HR 대상 및 DB 배정 → 201 상세, 400 입력·기간, 404 체계, 409 REGULAR_RUN_EXISTS, 401/403/503. */
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize("@perm.has('payroll:createRun')")
  public RunData.Detail create(@RequestBody RunTargets.Create request) {
    var user = TenantContext.current();
    return targets.create(user.tenantId(), RunValidation.actor(user.userId()), request);
  }

  /** DELETE /payroll-service/payroll/runs/{runId}?version= · payroll:editRun. 미확정 EXTRA와 종속 기록을 삭제한다.
   * 204 삭제, 400 버전 누락, 404 회사 내 정산 없음, 409 RUN_NOT_DELETABLE/VERSION_CONFLICT, 401/403.
   */
  @DeleteMapping("/{runId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("@perm.has('payroll:editRun')")
  public void delete(@PathVariable long runId, @RequestParam(required = false) Integer version) {
    edits.delete(TenantContext.current().tenantId(), runId, version);
  }

  /** GET /payroll-service/payroll/runs/{runId} · payroll:getRuns. 정산 ID → 200 합계·경고·항목·단계 이력, 404 RESOURCE_NOT_FOUND, 401/403. */
  @GetMapping("/{runId}")
  @PreAuthorize("@perm.has('payroll:getRuns')")
  public RunData.Detail detail(@PathVariable long runId) {
    return reads.detail(TenantContext.current().tenantId(), runId);
  }

  /** GET /payroll-service/payroll/runs/{runId}/lines · payroll:getRuns. 단계·부서·검색·경고 여부 → 200 전체 줄, 400 필터, 404 정산, 401/403. */
  @GetMapping("/{runId}/lines")
  @PreAuthorize("@perm.has('payroll:getRuns')")
  public RunData.Lines lines(@PathVariable long runId, @RequestParam(required = false) String step,
      @RequestParam(required = false) Long departmentId, @RequestParam(required = false) String q,
      @RequestParam(defaultValue = "false") boolean onlyWarnings) {
    return reads.lines(TenantContext.current().tenantId(), runId, step, departmentId, q, onlyWarnings);
  }

  /** POST /payroll-service/payroll/runs/{runId}/lines/batch · payroll:editRun. U 행·버전 → 200 저장 건수, 400 입력·수정 사유, 404 대상, 409 단계·버전·확정, 401/403. */
  @PostMapping("/{runId}/lines/batch")
  @PreAuthorize("@perm.has('payroll:editRun')")
  public RunEdits.Updated batch(@PathVariable long runId, @RequestBody RunEdits.Batch request) {
    var user = TenantContext.current();
    return edits.batch(user.tenantId(), runId, RunValidation.actor(user.userId()), request);
  }

  /** POST /payroll-service/payroll/runs/{runId}/targets/reload · payroll:editRun. TARGET 정산 → HR·급여 배정 비교 → 200 추가·삭제 수, 404 정산, 409 단계·확정, 401/403/503. */
  @PostMapping("/{runId}/targets/reload")
  @PreAuthorize("@perm.has('payroll:editRun')")
  public RunTargets.Reloaded reload(@PathVariable long runId) {
    return targets.reload(TenantContext.current().tenantId(), runId);
  }

  /** GET /payroll-service/payroll/runs/{runId}/attendance/template.xlsx · payroll:editRun. 포함 줄 → 200 xlsx 다운로드, 404 정산, 401/403. */
  @GetMapping(path = "/{runId}/attendance/template.xlsx", produces = XLSX)
  @PreAuthorize("@perm.has('payroll:editRun')")
  public ResponseEntity<byte[]> template(@PathVariable long runId) {
    var template = edits.template(TenantContext.current().tenantId(), runId);
    return ResponseEntity.ok().contentType(MediaType.parseMediaType(XLSX))
        .header(HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(template.filename(), StandardCharsets.UTF_8).build().toString())
        .body(template.content());
  }

  /** POST /payroll-service/payroll/runs/{runId}/attendance/upload · payroll:editRun. multipart file → 200 변경·제외·없는 사번, 400 INVALID_EXCEL, 404 정산, 409 단계·확정, 401/403. */
  @PostMapping(path = "/{runId}/attendance/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("@perm.has('payroll:editRun')")
  public RunEdits.Uploaded upload(@PathVariable long runId, @RequestParam(required = false) MultipartFile file) {
    return edits.upload(TenantContext.current().tenantId(), runId, file);
  }

  /**
   * 정산 근태 가져오기 — POST /payroll-service/payroll/runs/{runId}/attendance/import (내부 /payroll/runs/{runId}/attendance/import).
   * 권한 payroll:editRun, tenant 토큰. 요청 본문 없음. 토큰 회사와 정산 ID → RunAttendanceImport → 200 updated·skipped·missing.
   * 오류 400 VALIDATION_FAILED, 401 인증 필요, 403 ACCESS_DENIED, 404 RESOURCE_NOT_FOUND, 503 SERVICE_UNAVAILABLE.
   * 409 STEP_LOCKED, RUN_ALREADY_CONFIRMED, NOT_SUPPORTED_FOR_EXTRA, VERSION_CONFLICT.
   */
  @PostMapping("/{runId}/attendance/import")
  @PreAuthorize("@perm.has('payroll:editRun')")
  public RunEdits.Imported importAttendance(@PathVariable long runId) {
    return attendanceImport.importAttendance(TenantContext.current().tenantId(), runId);
  }

  /** POST /payroll-service/payroll/runs/{runId}/calculate · payroll:editRun. keepEdited → 200 다시 계산한 상세, 400 RULE_NOT_FOUND, 404 정산, 409 단계·확정, 401/403. */
  @PostMapping("/{runId}/calculate")
  @PreAuthorize("@perm.has('payroll:editRun')")
  public RunData.Detail calculate(@PathVariable long runId, @RequestBody(required = false) RunEdits.Calculate request) {
    return edits.calculate(TenantContext.current().tenantId(), runId, request == null || !Boolean.FALSE.equals(request.keepEdited()));
  }

  /** POST /payroll-service/payroll/runs/{runId}/steps/{step}/lock · payroll:confirmRun. 단계·버전 → 다음 단계 및 이력 200, 400 검증·기준 누락, 404, 409 순서·버전·확정, 401/403. */
  @PostMapping("/{runId}/steps/{step}/lock")
  @PreAuthorize("@perm.has('payroll:confirmRun')")
  public RunData.Detail lock(@PathVariable long runId, @PathVariable String step, @RequestBody RunEdits.StepRequest request) {
    var user = TenantContext.current();
    return edits.move(user.tenantId(), runId, RunValidation.actor(user.userId()), step, request, true);
  }

  /** POST /payroll-service/payroll/runs/{runId}/steps/{step}/unlock · payroll:confirmRun. 이전 단계·버전·사유 → 200 상세, 400 REASON_REQUIRED, 404, 409 순서·버전·확정, 401/403. */
  @PostMapping("/{runId}/steps/{step}/unlock")
  @PreAuthorize("@perm.has('payroll:confirmRun')")
  public RunData.Detail unlock(@PathVariable long runId, @PathVariable String step, @RequestBody RunEdits.StepRequest request) {
    var user = TenantContext.current();
    return edits.move(user.tenantId(), runId, RunValidation.actor(user.userId()), step, request, false);
  }

  /** POST /payroll-service/payroll/runs/{runId}/confirm · payroll:confirmRun. REVIEW 버전·force·사유 → HR 인적 정보와 확정 상세 200, 400 사유, 404, 409 경고·순서·버전·확정, 401/403/503. */
  @PostMapping("/{runId}/confirm")
  @PreAuthorize("@perm.has('payroll:confirmRun')")
  public RunData.Detail confirm(@PathVariable long runId, @RequestBody RunEdits.Confirm request) {
    var user = TenantContext.current();
    return edits.confirm(user.tenantId(), runId, RunValidation.actor(user.userId()), request);
  }
}

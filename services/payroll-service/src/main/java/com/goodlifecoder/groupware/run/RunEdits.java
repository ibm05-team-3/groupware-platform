package com.goodlifecoder.groupware.run;

import static com.goodlifecoder.groupware.run.RunData.*;

import com.goodlifecoder.groupware.attendance.AttendanceQueryPort.Summary;
import com.goodlifecoder.groupware.employee.EmployeeQueryPort;
import com.goodlifecoder.groupware.employee.EmployeeQueryPort.Employee;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.node.ObjectNode;

/** 정산 행을 먼저 잠근 뒤 근태·수기 입력·단계 변경을 같은 트랜잭션에 저장한다. */
@Service
class RunEdits {
  private final RunRepository repository;
  private final RunService reads;
  private final RunCalculation calculation;
  private final EmployeeQueryPort employees;

  RunEdits(RunRepository repository, RunService reads, RunCalculation calculation, EmployeeQueryPort employees) {
    this.repository = repository;
    this.reads = reads;
    this.calculation = calculation;
    this.employees = employees;
  }

  /** 단계별 전송 필드를 확인하고 줄 버전이 모두 맞을 때 한꺼번에 반영한다. */
  @Transactional
  public Updated batch(UUID tenant, long id, UUID actor, Batch request) {
    Run run = lock(tenant, id);
    if (request.rows() == null) throw RunProblem.invalid("rows", "REQUIRED");
    var lines = repository.lines(tenant, id).stream().collect(Collectors.toMap(Line::id, Function.identity()));
    var items = run.status() == Step.REVIEW ? repository.items(tenant, id) : Map.<Long, List<Item>>of();
    var basis = run.status() == Step.REVIEW ? calculation.basis(tenant, run) : null;
    var seen = new HashSet<Long>();
    for (int i = 0; i < request.rows().size(); i++) {
      var row = request.rows().get(i);
      if (row == null || !"U".equals(row.path("rowStatus").asString(null))) {
        throw RunValidation.row(i, "rowStatus", "INVALID_VALUE");
      }
      long lineId = RunValidation.requiredLong(row, "id", i);
      if (!seen.add(lineId)) throw RunValidation.row(i, "id", "INVALID_VALUE");
      Line line = lines.get(lineId);
      if (line == null) throw RunProblem.notFound();
      if (RunValidation.requiredLong(row, "version", i) != line.version()) throw RunProblem.version();
      RunValidation.fields(row, run.status());
      switch (run.status()) {
        case TARGET -> target(tenant, run, line, row, i);
        case ATTENDANCE -> repository.updateAttendance(tenant, id, line, RunValidation.attendance(row, line.attendance(), i));
        case REVIEW -> review(tenant, run, line, row, i, actor, items.getOrDefault(lineId, List.of()), basis);
        default -> throw RunValidation.stepLocked();
      }
    }
    repository.finish(tenant, run, run.status(), null, true);
    return new Updated(0, request.rows().size(), 0);
  }

  private void target(UUID tenant, Run run, Line line, ObjectNode row, int index) {
    var includeValue = row.get("included");
    if (includeValue != null && !includeValue.isBoolean()) throw RunValidation.row(index, "included", "INVALID_VALUE");
    boolean included = includeValue == null ? line.included() : includeValue.booleanValue();
    if (included && line.assignmentId() == null) throw RunValidation.row(index, "included", "ASSIGNMENT_REQUIRED");
    var reasonValue = row.get("excludeReason");
    if (reasonValue != null && !reasonValue.isNull() && !reasonValue.isString()) {
      throw RunValidation.row(index, "excludeReason", "INVALID_VALUE");
    }
    String reason = reasonValue == null ? line.excludeReason() : reasonValue.asString(null);
    if (!included && (reason == null || reason.isBlank())) throw RunValidation.row(index, "excludeReason", "REQUIRED");
    if (RunValidation.invalidText(reason, 500)) throw RunValidation.row(index, "excludeReason", "INVALID_VALUE");
    repository.updateTarget(tenant, run, line, included, included ? null : reason);
  }

  private void review(UUID tenant, Run run, Line line, ObjectNode row, int index, UUID actor,
      List<Item> current, RunCalculation.Basis basis) {
    var changes = row.get("items");
    if (changes == null || changes.isNull()) throw RunValidation.row(index, "items", "REQUIRED");
    if (!changes.isArray()) throw RunValidation.row(index, "items", "INVALID_VALUE");
    var items = new LinkedHashMap<Long, Item>();
    current.forEach(item -> items.put(item.element().id(), item));
    var seen = new HashSet<Long>();
    for (var cell : changes) {
      long element = RunValidation.requiredLong(cell, "elementId", index);
      var item = items.get(element);
      if (item == null || !seen.add(element)) throw RunValidation.row(index, "items.elementId", "INVALID_VALUE");
      long amount = RunValidation.requiredLong(cell, "amount", index);
      if (amount < 0 || amount > 999_999_999_999_999L) throw RunValidation.row(index, "items.amount", "INVALID_VALUE");
      if (run.policy().extra() && item.element().payment()) {
        items.put(element, item.input(amount));
        continue;
      }
      var reasonValue = cell.get("editReason");
      String reason = reasonValue != null && reasonValue.isString() ? reasonValue.asString() : null;
      if (reason == null || reason.isBlank()) throw RunProblem.bad("EDIT_REASON_REQUIRED", "금액 수정 사유를 입력하세요.");
      if (RunValidation.invalidText(reason, 500)) throw RunValidation.row(index, "items.editReason", "INVALID_VALUE");
      items.put(element, item.edit(amount, reason, actor));
    }
    if (!changes.isEmpty()) calculation.review(tenant, run, line, List.copyOf(items.values()), basis);
  }

  /** 포함 줄만 사번 순으로 나열한 엑셀을 돌려준다. 조회이므로 단계 이동 후에도 내려받을 수 있다. */
  @Transactional(readOnly = true)
  public Template template(UUID tenant, long id) {
    var run = repository.find(tenant, id, false);
    return new Template("attendance-" + run.month() + ".xlsx", AttendanceWorkbook.template(repository.lines(tenant, id)));
  }

  /** 전체 파일을 검증한 후 값이 있는 셀만 반영한다. 미등록 사번과 제외 행은 서로 구분한다. */
  @Transactional
  public Uploaded upload(UUID tenant, long id, MultipartFile file) {
    var run = lock(tenant, id);
    RunValidation.stage(run, Step.ATTENDANCE);
    var rows = AttendanceWorkbook.read(file);
    var byEmpNo = repository.lines(tenant, id).stream().collect(Collectors.groupingBy(line -> line.person().empNo()));
    var missing = new ArrayList<String>();
    var ambiguous = new ArrayList<RunProblem.FieldError>();
    int skipped = 0;
    int updated = 0;
    for (var row : rows) {
      var matches = byEmpNo.get(row.empNo());
      if (matches == null) {
        missing.add(row.empNo());
      } else if (matches.size() > 1) {
        ambiguous.add(new RunProblem.FieldError(row.number(), "empNo", "AMBIGUOUS_EMP_NO"));
      } else {
        Line line = matches.getFirst();
        if (!line.included()) skipped++;
        else if (row.hasValues()) {
          repository.updateAttendance(tenant, id, line, row.merge(line.attendance()));
          updated++;
        }
      }
    }
    if (!ambiguous.isEmpty()) throw AttendanceWorkbook.invalid(ambiguous);
    repository.finish(tenant, run, run.status(), null, true);
    return new Uploaded(updated, skipped, missing);
  }

  /**
   * 근태 가져오기 저장 — RunAttendanceImport → 정산 잠금 → 기존 근태 저장·정산 갱신.
   * 조회 당시 버전과 직원별 합계를 받아 야간을 보존하고, 이후 수정이나 단계 이동이 있었으면 409를 반환한다.
   */
  @Transactional
  public Imported applyAttendanceImport(UUID tenant, long id, int version, Map<Long, Summary> summaries) {
    // 1) 근태 호출 사이에 다른 요청이 반영됐다면 받은 합계로 덮어쓰지 않는다.
    var run = repository.find(tenant, id, true);
    RunValidation.attendanceImport(run);
    RunValidation.runVersion(run, version);
    var missing = new ArrayList<MissingAttendance>();
    int updated = 0;
    int skipped = 0;
    // 2) 포함 줄의 네 값만 저장한다. 응답에 없는 줄과 제외 줄에는 쓰지 않는다.
    for (var line : repository.lines(tenant, id)) {
      if (!line.included()) {
        skipped++;
        continue;
      }
      var summary = summaries.get(line.employeeId());
      if (summary == null) {
        missing.add(new MissingAttendance(line.employeeId(), line.person().empNo(), line.person().name()));
        continue;
      }
      repository.updateAttendance(tenant, id, line, new Attendance(summary.workDays(), summary.workHours(),
          summary.overtimeHours(), line.attendance().nightHours(), summary.holidayHours()));
      updated++;
    }
    // 3) 반영이 있었다면 기존 방식으로 정산 합계와 버전을 갱신한다. 단계는 그대로다.
    if (updated > 0) repository.finish(tenant, run, run.status(), null, true);
    return new Imported(updated, skipped, List.copyOf(missing));
  }

  /** REVIEW에서만 수동 전체 재계산을 실행한다. 단계 이동 시에는 항상 수기값을 유지한다. */
  @Transactional
  public Detail calculate(UUID tenant, long id, boolean keepEdited) {
    var run = lock(tenant, id);
    RunValidation.stage(run, Step.REVIEW);
    calculation.calculate(tenant, run, keepEdited);
    return finish(tenant, run, run.status(), null);
  }

  /** 정산 마스터 버전과 전이 규칙을 확인하고 ATTENDANCE 잠금 시 전 줄을 계산한다. */
  @Transactional
  public Detail move(UUID tenant, long id, UUID actor, String requested, StepRequest request, boolean locking) {
    var run = lock(tenant, id);
    RunValidation.runVersion(run, request.version());
    Step step = RunValidation.parseStep(requested);
    Step next = run.policy().move(run.status(), step, locking);
    String reason = RunValidation.reason(request.reason(), !locking);
    if (locking && next == Step.REVIEW) calculation.calculate(tenant, run, true);
    repository.log(tenant, id, step, locking ? "LOCK" : "UNLOCK", reason, actor);
    return finish(tenant, run, next, null);
  }

  /** 경고·버전을 검사한 뒤 HR 인적 정보와 최종 상태/감사 이력을 원자적으로 확정한다. */
  @Transactional
  public Detail confirm(UUID tenant, long id, UUID actor, Confirm request) {
    var run = lock(tenant, id);
    RunValidation.runVersion(run, request.version());
    if (run.status() != Step.REVIEW) throw RunValidation.order();
    var lines = repository.lines(tenant, id);
    var warnings = RunService.warnings(run, lines);
    boolean force = Boolean.TRUE.equals(request.force());
    if (!force && (warnings.attendanceMissing() > 0 || warnings.largeChange() > 0
        || warnings.amountMissing() > 0 || run.policy().extra() && warnings.unassigned() > 0)) {
      var problem = RunProblem.conflict("UNRESOLVED_WARNINGS", "확인 필요 건을 먼저 검토하세요.");
      problem.getBody().setProperty("warnings", warnings);
      throw problem;
    }
    String reason = RunValidation.reason(request.reason(), force);
    var ids = lines.stream().filter(Line::included).map(Line::employeeId).toList();
    var fresh = new HashMap<Long, Employee>();
    try {
      for (int from = 0; from < ids.size(); from += EmployeeQueryPort.MAX_REQUEST_SIZE) {
        employees.findByIds(tenant, ids.subList(from, Math.min(from + EmployeeQueryPort.MAX_REQUEST_SIZE, ids.size())))
            .forEach(employee -> fresh.put(employee.id(), employee));
      }
    } catch (ErrorResponseException | org.springframework.web.client.RestClientException failure) {
      throw new RunProblem(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
          "직원 정보 서비스에 연결할 수 없습니다. 잠시 후 다시 시도하세요.");
    }
    for (var line : lines) {
      var data = fresh.get(line.employeeId());
      if (line.included() && data != null) {
        repository.updatePerson(tenant, run, line, line.assignmentId(), line.person().refresh(data), true, line.excludeReason());
      }
    }
    repository.log(tenant, id, Step.CONFIRMED, "LOCK", reason, actor);
    return finish(tenant, run, Step.CONFIRMED, actor);
  }

  private Run lock(UUID tenant, long id) {
    var run = repository.find(tenant, id, true);
    RunValidation.writable(run);
    return run;
  }

  /** 확정 전 추가 정산을 없던 것으로 되돌린다. 마스터 잠금과 버전 확인 뒤 자식부터 제거한다. */
  @Transactional
  public void delete(UUID tenant, long id, Integer version) {
    var run = repository.find(tenant, id, true);
    if (!run.policy().extra() || run.status() != Step.TARGET && run.status() != Step.REVIEW) {
      throw RunProblem.conflict("RUN_NOT_DELETABLE", "대상 확인 또는 금액 검토 단계의 추가 급여만 삭제할 수 있습니다.");
    }
    RunValidation.runVersion(run, version);
    var items = repository.items(tenant, id);
    for (var line : repository.lines(tenant, id)) {
      items.getOrDefault(line.id(), List.of()).forEach(item -> repository.deleteItem(tenant, item));
      repository.deleteLine(tenant, id, line);
    }
    repository.deleteExtra(tenant, run);
  }

  private Detail finish(UUID tenant, Run run, Step next, UUID actor) {
    repository.finish(tenant, run, next, actor, true);
    return reads.detailFor(tenant, repository.find(tenant, run.id(), false));
  }

  record Batch(List<ObjectNode> rows) {
    @Override public String toString() { return "Batch[count=" + (rows == null ? 0 : rows.size()) + "]"; }
  }
  record Updated(int created, int updated, int deleted) {}
  record Uploaded(int updated, int skipped, List<String> notFound) {}
  record Imported(int updated, int skipped, List<MissingAttendance> missing) {
    @Override public String toString() {
      return "Imported[updated=" + updated + ", skipped=" + skipped + ", missing=" + missing.size() + "]";
    }
  }
  record MissingAttendance(long employeeId, String empNo, String employeeName) {}
  record Template(String filename, byte[] content) {}
  record StepRequest(String reason, Integer version) {}
  record Confirm(Boolean force, String reason, Integer version) {}
  record Calculate(Boolean keepEdited) {}
}

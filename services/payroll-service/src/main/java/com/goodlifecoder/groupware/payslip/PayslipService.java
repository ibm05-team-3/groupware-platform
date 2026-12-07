package com.goodlifecoder.groupware.payslip;

import static com.goodlifecoder.groupware.payslip.PayslipData.*;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** 관리자 발급·조회·앱 공개를 같은 회사의 확정 정산과 명세서로 제한한다. */
@Service
class PayslipService {
  private static final Set<String> TIME_CALCULATIONS = Set.of("HOURLY_X_HOURS", "ORDINARY_HOURLY_X_RATE");
  private final PayslipRepository repository;
  private final JsonMapper json;

  PayslipService(PayslipRepository repository, JsonMapper json) {
    this.repository = repository;
    this.json = json;
  }

  /** 정산을 잠그고 모든 포함 줄의 필수값 확인이 끝난 뒤 미발급 줄만 JSON으로 고정한다. */
  @Transactional
  public Issued issue(UUID tenant, long runId) {
    Run run = repository.lockRun(tenant, runId);
    if (!Set.of("CONFIRMED", "SENT").contains(run.status())) {
      throw new PayslipProblem(HttpStatus.CONFLICT, "RUN_NOT_CONFIRMED", "확정 후에 명세서를 발급할 수 있습니다.");
    }
    var sources = repository.sources(tenant, runId);
    var pending = sources.stream().filter(line -> !line.issued()).toList();
    int skipped = sources.size() - pending.size();
    if (pending.isEmpty()) return new Issued(0, skipped);

    // 1) 한 줄이라도 필수값이 비면 번호와 명세서를 하나도 쓰지 않는다.
    var items = repository.items(tenant, runId);
    validateSources(run, sources, items);
    String prefix = run.month() + (run.extra() ? "-E-" : "-R-");
    int number = repository.lastNumber(tenant, prefix);
    if (pending.size() > 999999 - number) throw numberConflict();

    // 2) 화면에서 다시 원본을 조합하지 않도록 모든 지급·공제·근태와 계산 근거를 복사한다.
    try {
      for (var line : pending) {
        String slipNo = prefix + String.format(Locale.ROOT, "%06d", ++number);
        var view = snapshot(slipNo, run, line, items.getOrDefault(line.id(), List.of()));
        repository.insert(tenant, runId, line, slipNo, json.writeValueAsString(view));
      }
    } catch (DuplicateKeyException conflict) {
      throw numberConflict();
    }
    return new Issued(pending.size(), skipped);
  }

  /** 화면이 문제 줄과 필드를 한꺼번에 찾을 수 있도록 전체 누락 정보를 반환한다. */
  private void validateSources(Run run, List<Source> lines, java.util.Map<Long, List<LineItem>> byLine) {
    var invalidIds = new ArrayList<Long>();
    var fields = new LinkedHashSet<String>();
    for (var line : lines) {
      var missing = new ArrayList<String>();
      if (missingIdentity(line.employee().empNo())) missing.add("empNo");
      if (missingIdentity(line.employee().name())) missing.add("employeeName");
      if (run.date() == null) missing.add("payDate");
      if (line.payment() == null) missing.add("totalPayment");
      if (line.deduction() == null) missing.add("totalDeduction");
      if (line.net() == null) missing.add("netPay");
      var items = byLine.getOrDefault(line.id(), List.of());
      if (items.stream().noneMatch(item -> "PAYMENT".equals(item.kind()))) missing.add("payments");
      // 추가 지급에는 근태 계산이 없고 항목 설정과 관계없이 담당자가 금액을 입력한다.
      if (!run.extra() && items.stream().anyMatch(item -> TIME_CALCULATIONS.contains(item.calcType()) && blank(item.detail()))) {
        missing.add("calcDetail");
      }
      if (!missing.isEmpty()) {
        invalidIds.add(line.id());
        fields.addAll(missing);
      }
    }
    if (!invalidIds.isEmpty()) {
      var error = new PayslipProblem(HttpStatus.BAD_REQUEST, "PAYSLIP_REQUIRED_FIELD_MISSING",
          "명세서 필수 기재사항이 누락되었습니다.");
      error.getBody().setProperty("lineIds", invalidIds);
      error.getBody().setProperty("fields", List.copyOf(fields));
      throw error;
    }
  }

  private Snapshot snapshot(String number, Run run, Source line, List<LineItem> items) {
    var payments = new ArrayList<Value>();
    var deductions = new ArrayList<Value>();
    var methods = new ArrayList<Method>();
    for (var item : items) {
      var values = "PAYMENT".equals(item.kind()) ? payments : deductions;
      values.add(new Value(item.name(), item.amount()));
      String formula = blank(item.detail()) ? (run.extra() ? null : item.formula()) : item.detail();
      if (!blank(formula)) methods.add(new Method(item.name(), formula));
    }
    return new Snapshot(number, null, line.employee(), run.month(), run.date(), run.from(), run.to(),
        run.runType(), run.extraKind(), run.name(), payments, deductions, line.payment(), line.deduction(), line.net(),
        methods, run.extra() ? null : line.attendance(), line.footer());
  }

  /** 관리자 그리드는 발급 스냅샷과 최근 발송 결과를 읽는다. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Page list(UUID tenant, YearMonth month, String type, Long department, String status, String q, int page, int size) {
    if (page < 0) throw PayslipProblem.invalid("page", "INVALID_VALUE");
    if (size < 1 || size > 100) throw PayslipProblem.invalid("size", "INVALID_VALUE");
    if (type != null && !Set.of("REGULAR", "EXTRA").contains(type)) throw PayslipProblem.invalid("runType", "INVALID_VALUE");
    if (status != null && !Set.of("NOT_SENT", "SENT", "FAILED", "READ").contains(status)) {
      throw PayslipProblem.invalid("status", "INVALID_VALUE");
    }
    return repository.list(tenant, month, type, department, status, q, page, size);
  }

  /** 관리자 확인은 직원에게 실제 교부된 증거인 readAt에 영향을 주지 않는다. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminDetail detail(UUID tenant, long slip) {
    var value = repository.admin(tenant, slip);
    return new AdminDetail(value.id(), json.readValue(value.json(), Snapshot.class), value.status(), value.sentAt(),
        value.readAt(), repository.deliveries(tenant, slip));
  }

  /** 발송은 앱 공개를 뜻한다. 대상 모두의 회사 확인 후 공개 상태와 발송 시도를 원자적으로 기록한다. */
  @Transactional
  public Sent send(UUID tenant, UUID actor, Send request) {
    if (request.channels() == null || request.channels().isEmpty()) throw PayslipProblem.invalid("channels", "REQUIRED");
    if (request.channels().stream().anyMatch(channel -> !"APP".equals(channel))) {
      throw PayslipProblem.invalid("channels", "NOT_SUPPORTED");
    }
    if (request.payslipIds() == null || request.payslipIds().isEmpty()) {
      throw PayslipProblem.invalid("payslipIds", "REQUIRED");
    }
    if (request.payslipIds().size() > 2000 || request.payslipIds().stream().anyMatch(id -> id == null || id < 1)) {
      throw PayslipProblem.invalid("payslipIds", "INVALID_VALUE");
    }
    var ids = request.payslipIds().stream().distinct().toList();
    var targets = repository.targets(tenant, ids);
    var found = targets.stream().map(Target::id).collect(Collectors.toSet());
    var missing = ids.stream().filter(id -> !found.contains(id)).toList();
    if (!missing.isEmpty()) {
      var error = PayslipProblem.notFound();
      error.getBody().setProperty("payslipIds", missing);
      throw error;
    }

    // 정산 ID 순으로 잠그고 나서 명세서를 변경한다. 발급도 같은 정산 행을 잠근다.
    var runs = targets.stream().map(Target::runId).distinct().sorted().map(id -> repository.lockRun(tenant, id)).toList();
    targets.forEach(target -> repository.send(tenant, target.id(), actor));
    runs.forEach(run -> repository.markRunSent(tenant, run));
    return new Sent(targets.size(), 0, List.of());
  }

  private PayslipProblem numberConflict() {
    return new PayslipProblem(HttpStatus.CONFLICT, "PAYSLIP_NUMBER_CONFLICT", "명세서 발급번호를 할당할 수 없습니다.");
  }

  private boolean missingIdentity(String value) {
    return blank(value) || "-".equals(value.strip()) || "(정보 없음)".equals(value.strip());
  }

  private boolean blank(String value) { return value == null || value.isBlank(); }
}

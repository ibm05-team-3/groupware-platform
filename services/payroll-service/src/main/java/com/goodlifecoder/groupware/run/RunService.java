package com.goodlifecoder.groupware.run;

import static com.goodlifecoder.groupware.run.RunData.*;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 화면 목록·상세·줄 조회를 같은 회사의 저장소와 연결한다. */
@Service
class RunService {
  private final RunRepository repository;

  RunService(RunRepository repository) { this.repository = repository; }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Page list(UUID tenant, Integer year, String type, String status, int page, int size) {
    if (year != null && (year < 1 || year > 9999)) throw RunProblem.invalid("year", "INVALID_VALUE");
    if (page < 0) throw RunProblem.invalid("page", "INVALID_VALUE");
    if (size < 1 || size > 100) throw RunProblem.invalid("size", "INVALID_VALUE");
    if (type != null && !Set.of("REGULAR", "EXTRA").contains(type)) throw RunProblem.invalid("runType", "INVALID_VALUE");
    if (status != null) validateStep("status", status);
    return repository.list(tenant, year, type, status, page, size);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Detail detail(UUID tenant, long id) {
    var run = repository.find(tenant, id, false);
    return detailFor(tenant, run);
  }

  /** 변경 응답은 같은 트랜잭션에서 갱신된 정산과 경고·컬럼을 읽는다. */
  Detail detailFor(UUID tenant, Run run) {
    var columns = new LinkedHashMap<Long, Column>();
    repository.items(tenant, run.id()).values().stream().flatMap(List::stream).map(Item::element)
        .sorted(Comparator.comparing((Element e) -> !e.payment()).thenComparingInt(Element::sortOrder).thenComparingLong(Element::id))
        .forEach(e -> columns.putIfAbsent(e.id(), new Column(e.id(), e.name(), e.kind(), e.sortOrder())));
    var summary = new Summary(run.headcount(), run.payment(), run.deduction(), run.net(),
        run.policy().extra() ? null : repository.previousTotal(tenant, run.month()), warnings(run, repository.lines(tenant, run.id())));
    return new Detail(run.id(), run.runType(), run.extraKind(), run.name(), run.month(), run.payDate(), run.from(),
        run.to(), run.structureId(), run.status(), summary, List.copyOf(columns.values()),
        repository.logs(tenant, run.id()), run.version());
  }

  /** 5-3 상세와 확정의 경고 객체를 같은 기준으로 구한다. */
  static Warnings warnings(Run run, List<Line> lines) {
    boolean extra = run.policy().extra();
    return new Warnings(lines.stream().filter(line -> line.assignmentId() == null && (!extra || line.included())).count(),
        lines.stream().filter(line -> line.included() && line.attendanceMissing()).count(),
        lines.stream().filter(Line::largeChange).count(),
        extra ? lines.stream().filter(line -> line.included() && line.payment() == 0).count() : 0);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Lines lines(UUID tenant, long runId, String step, Long dept, String q, boolean onlyWarnings) {
    var run = repository.find(tenant, runId, false);
    Step requested = step == null ? run.status() : validateStep("step", step);
    boolean includeItems = requested == Step.REVIEW;
    var values = includeItems ? repository.items(tenant, runId) : java.util.Map.<Long, List<Item>>of();
    String needle = q == null ? "" : q.toLowerCase(Locale.ROOT);
    return new Lines(repository.lines(tenant, runId).stream()
        .filter(line -> dept == null || dept.equals(line.person().departmentId()))
        .filter(line -> line.person().empNo().toLowerCase(Locale.ROOT).contains(needle)
            || line.person().name().toLowerCase(Locale.ROOT).contains(needle))
        .filter(line -> !onlyWarnings || line.warning() || run.policy().extra() && line.included() && line.payment() == 0)
        .map(line -> {
          var p = line.person();
          var a = line.attendance();
          var items = includeItems ? values.getOrDefault(line.id(), List.of()).stream()
              .map(i -> new ItemView(i.element().id(), i.element().name(), i.element().kind(),
                  i.calculated(), i.amount(), i.detail(), i.edited(), i.reason())).toList() : null;
          return new LineView(line.id(), line.employeeId(), line.assignmentId(), p.empNo(), p.name(), p.departmentId(),
              p.departmentName(), p.gradeName(), p.positionName(), line.included(), line.excludeReason(), a.workDays(),
              a.workHours(), a.overtimeHours(), a.nightHours(), a.holidayHours(), line.attendanceMissing(),
              line.payment(), line.deduction(), line.net(), line.changeRate(), items, line.version());
        }).toList());
  }

  private Step validateStep(String field, String value) {
    try { return Step.valueOf(value); }
    catch (IllegalArgumentException error) { throw RunProblem.invalid(field, "INVALID_VALUE"); }
  }
}

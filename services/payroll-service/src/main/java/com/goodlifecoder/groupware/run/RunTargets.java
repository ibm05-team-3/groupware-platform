package com.goodlifecoder.groupware.run;

import static com.goodlifecoder.groupware.run.RunData.*;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.goodlifecoder.groupware.employee.EmployeeQueryPort;
import com.goodlifecoder.groupware.employee.EmployeeQueryPort.Employee;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 정산 생성·대상 다시 불러오기에서 HR 날짜와 급여 배정 이력을 합쳐 직원을 선정한다. */
@Service
class RunTargets {
  private final RunRepository repository;
  private final RunService reads;
  private final EmployeeQueryPort employees;
  private final TransactionTemplate transactions;

  RunTargets(RunRepository repository, RunService reads, EmployeeQueryPort employees, PlatformTransactionManager manager) {
    this.repository = repository;
    this.reads = reads;
    this.employees = employees;
    transactions = new TransactionTemplate(manager);
  }

  /** HR 날짜 조회를 마친 뒤 한 트랜잭션에서 정산과 대상을 저장한다. */
  public Detail create(UUID tenant, UUID actor, Create request) {
    var month = request.payMonth();
    if (month == null) throw RunProblem.invalid("payMonth", "REQUIRED");
    if (month.getYear() < 1 || month.getYear() > 9999) throw RunProblem.invalid("payMonth", "INVALID_VALUE");
    if (request.runType() == null) throw RunProblem.invalid("runType", "REQUIRED");
    if (!"REGULAR".equals(request.runType())) throw RunProblem.invalid("runType", "INVALID_VALUE");
    String name = request.name() == null || request.name().isBlank() ? month + " 정기 급여" : request.name();
    if (RunValidation.invalidText(name, 100)) throw RunProblem.invalid("name", "INVALID_VALUE");
    if (repository.regularExists(tenant, month)) throw duplicate();
    var plan = plan(tenant, request);
    try {
      return transactions.execute(tx -> {
        var refs = references(tenant, plan.people(), plan.dates());
        Long structureId = request.structureId() == null ? soleStructure(refs) : request.structureId();
        // 기본값을 추론한 이후 배정이나 체계 규칙이 바뀌었다면 날짜가 다른 대상을 저장하지 않는다.
        if (!Objects.equals(plan.structureId(), structureId)) throw RunProblem.version();
        if (structureId != null) {
          var current = repository.structure(tenant, structureId, true, request.structureId() != null);
          if (current == null) throw RunProblem.notFound();
          if (!plan.dates().equals(dates(request, current))) throw RunProblem.version();
        }
        long id = repository.insert(tenant, name, month, plan.dates(), structureId, actor);
        var run = repository.find(tenant, id, true);
        sync(tenant, run, plan.people(), refs, request.structureId());
        repository.finish(tenant, run, Step.TARGET, null, false);
        return reads.detailFor(tenant, repository.find(tenant, id, false));
      });
    } catch (DuplicateKeyException conflict) {
      throw duplicate();
    }
  }

  /** HR은 트랜잭션 밖에서 읽고, TARGET을 다시 확인한 뒤 가장 최신 포함 체크를 보존한다. */
  public Reloaded reload(UUID tenant, long id) {
    Run preview = repository.find(tenant, id, false);
    RunValidation.writable(preview);
    RunValidation.stage(preview, Step.TARGET);
    var dates = new Dates(preview.payDate(), preview.from(), preview.to());
    var people = people(tenant, dates.from(), dates.to());
    return transactions.execute(tx -> {
      Run run = repository.find(tenant, id, true);
      RunValidation.writable(run);
      RunValidation.stage(run, Step.TARGET);
      var result = sync(tenant, run, people, references(tenant, people, dates), run.structureId());
      repository.finish(tenant, run, run.status(), null, true);
      return result;
    });
  }

  /** 명시 체계가 없으면 요청 기간 또는 귀속월 양 끝으로 체계를 추론한 뒤 실제 기간을 다시 조회한다. */
  private Plan plan(UUID tenant, Create request) {
    if (request.structureId() != null) {
      var structure = repository.structure(tenant, request.structureId(), false, true);
      if (structure == null) throw RunProblem.notFound();
      var dates = dates(request, structure);
      return new Plan(structure.id(), dates, people(tenant, dates.from(), dates.to()));
    }

    var month = request.payMonth();
    LocalDate from = request.periodFrom() == null ? month.atDay(1) : request.periodFrom();
    LocalDate to = request.periodTo() == null ? month.atEndOfMonth() : request.periodTo();
    // 단일 날짜만 넘어왔고 월 기본값과 엇갈리면, 추론용 조회에는 넘어온 날짜도 포함한다.
    if (to.isBefore(from)) {
      if (request.periodFrom() == null) from = to;
      else if (request.periodTo() == null) to = from;
      else throw invalidPeriod();
    }
    var candidates = people(tenant, from, to);
    Long inferred = soleStructure(references(tenant, candidates, new Dates(null, from, to)));
    var structure = inferred == null ? null : repository.structure(tenant, inferred, false, false);
    var dates = dates(request, structure);
    if (!dates.from().equals(from) || !dates.to().equals(to)) {
      candidates = people(tenant, dates.from(), dates.to());
      Long finalStructure = soleStructure(references(tenant, candidates, dates));
      if (!Objects.equals(inferred, finalStructure)) {
        // 실제 기간에 단일 체계가 성립하지 않으면 추론 날짜를 조용히 적용하지 않는다.
        dates(request, null);
        throw RunProblem.invalid("structureId", "INVALID_VALUE");
      }
    }
    return new Plan(inferred, dates, candidates);
  }

  private Dates dates(Create request, Structure structure) {
    LocalDate pay = request.payDate();
    LocalDate from = request.periodFrom();
    LocalDate to = request.periodTo();
    if (structure == null) {
      var errors = new ArrayList<Map<String, String>>();
      if (pay == null) errors.add(Map.of("field", "payDate", "code", "REQUIRED"));
      if (from == null) errors.add(Map.of("field", "periodFrom", "code", "REQUIRED"));
      if (to == null) errors.add(Map.of("field", "periodTo", "code", "REQUIRED"));
      if (!errors.isEmpty()) throw RunProblem.invalid(errors);
    } else {
      var month = request.payMonth();
      int day = structure.startDay();
      if (from == null) from = day == 1 ? month.atDay(1) : month.minusMonths(1).atDay(day);
      if (to == null) to = day == 1 ? month.atEndOfMonth() : month.atDay(day - 1);
      if (pay == null) {
        String rule = structure.payDayRule();
        if (!rule.matches("(THIS|NEXT)_MONTH_(0[1-9]|1[0-9]|2[0-8])")) {
          throw RunProblem.invalid("payDate", "INVALID_VALUE");
        }
        pay = (rule.startsWith("NEXT") ? month.plusMonths(1) : month)
            .atDay(Integer.parseInt(rule.substring(rule.lastIndexOf('_') + 1)));
      }
    }
    if (to.isBefore(from)) throw invalidPeriod();
    return new Dates(pay, from, to);
  }

  /** 양 끝에 존재한 직원을 합친다. 양쪽에 있으면 끝 날짜의 인적 정보와 양 끝의 휴직 여부를 사용한다. */
  private Map<Long, Candidate> people(UUID tenant, LocalDate from, LocalDate to) {
    var result = new LinkedHashMap<Long, Candidate>();
    addPeople(result, employees.findOnDate(tenant, from));
    if (!to.equals(from)) addPeople(result, employees.findOnDate(tenant, to));
    return result;
  }

  private void addPeople(Map<Long, Candidate> result, List<Employee> values) {
    for (Employee employee : values) {
      var prior = result.get(employee.id());
      result.put(employee.id(), new Candidate(employee,
          Boolean.TRUE.equals(employee.onLeave()) || prior != null && prior.onLeave()));
    }
  }

  private Map<Long, List<AssignmentRef>> references(UUID tenant, Map<Long, Candidate> people, Dates dates) {
    return repository.assignments(tenant, List.copyOf(people.keySet()), dates.from(), dates.to());
  }

  private Long soleStructure(Map<Long, List<AssignmentRef>> assignments) {
    var distinct = assignments.values().stream().map(list -> list.getFirst().structureId()).distinct().limit(2).toList();
    return distinct.size() == 1 ? distinct.getFirst() : null;
  }

  /** 회사·직원별 배정을 맞추고 새 행, 남은 행, 사라진 행만 각각 저장한다. */
  private Reloaded sync(UUID tenant, Run run, Map<Long, Candidate> people,
      Map<Long, List<AssignmentRef>> refs, Long filterStructure) {
    var left = repository.lines(tenant, run.id()).stream().collect(Collectors.toMap(Line::employeeId, Function.identity()));
    int added = 0;
    for (var entry : people.entrySet()) {
      long employee = entry.getKey();
      var options = refs.getOrDefault(employee, List.of());
      Long assignment = options.stream().filter(ref -> filterStructure == null || ref.structureId() == filterStructure)
          .map(AssignmentRef::id).findFirst().orElse(null);
      if (assignment == null && !options.isEmpty()) continue;
      var person = Person.initial(entry.getValue().employee());
      var line = left.remove(employee);
      boolean included = assignment != null && (line == null ? !entry.getValue().onLeave() : line.included());
      String reason = assignment == null ? "미배정" : line != null ? line.excludeReason()
          : entry.getValue().onLeave() ? "휴직" : null;
      if (line == null) {
        repository.insertLine(tenant, run.id(), employee, assignment, person, included, reason);
        added++;
      } else {
        repository.updatePerson(tenant, run.id(), line, assignment, person, included, reason);
      }
    }
    if (!left.isEmpty()) {
      var items = repository.items(tenant, run.id());
      for (var line : left.values()) {
        items.getOrDefault(line.id(), List.of()).forEach(item -> repository.deleteItem(tenant, item));
        repository.deleteLine(tenant, run.id(), line);
      }
    }
    return new Reloaded(added, left.size());
  }

  private RunProblem duplicate() {
    return RunProblem.conflict("REGULAR_RUN_EXISTS", "같은 귀속월 정기 급여 정산이 이미 있습니다.");
  }

  private RunProblem invalidPeriod() {
    return RunProblem.bad("PERIOD_INVALID", "정산 종료일은 시작일보다 빠를 수 없습니다.");
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record Create(String runType, YearMonth payMonth, String name, LocalDate payDate,
      LocalDate periodFrom, LocalDate periodTo, Long structureId) {}
  record Reloaded(int added, int removed) {}
  private record Plan(Long structureId, Dates dates, Map<Long, Candidate> people) {}
  private record Candidate(Employee employee, boolean onLeave) {}
}

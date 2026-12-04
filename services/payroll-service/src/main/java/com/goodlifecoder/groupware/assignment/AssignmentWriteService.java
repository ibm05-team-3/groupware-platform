package com.goodlifecoder.groupware.assignment;

import static com.goodlifecoder.groupware.assignment.AssignmentProblem.FieldError;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** HR 직원 확인 후 급여 DB의 배정 이력과 개인 항목을 같은 트랜잭션에서 저장한다. */
@Service
public class AssignmentWriteService {
  private final AssignmentService reads;
  private final AssignmentRepository repository;
  private final TransactionTemplate transaction;

  public AssignmentWriteService(AssignmentService reads, AssignmentRepository repository,
      PlatformTransactionManager manager) {
    this.reads = reads;
    this.repository = repository;
    this.transaction = new TransactionTemplate(manager);
  }

  /** 직원 확인 → 현재 배정 잠금 및 버전 검사 → 비교 저장 → 응답으로 쓸 상세 재조회. */
  public AssignmentView.Detail save(UUID tenant, long employeeId, AssignmentRequest request) {
    var employee = reads.requireEmployee(tenant, employeeId);
    return transaction.execute(status -> {
      var current = repository.lockCurrent(tenant, employeeId);
      AssignmentValidation.save(request, current != null, true);
      if (request.version() != null && (current == null || current.version() != request.version())) {
        throw AssignmentProblem.versionConflict();
      }
      apply(tenant, employeeId, current, request);
      return reads.detailFor(tenant, employee);
    });
  }

  /** 검증된 폼으로 현재 행을 수정하거나 이전 행을 닫고 새 배정을 만든다. */
  private void apply(UUID tenant, long employee, AssignmentRepository.Row current, AssignmentRequest request) {
    // 1) 이력 경계와 체계 사용 상태를 먼저 확인한다. 실패하면 기존 행을 건드리지 않는다.
    if (current != null && request.startDate().isBefore(current.startDate())) {
      throw AssignmentProblem.badRequest("START_DATE_BEFORE_CURRENT", "시작일을 현재 배정 시작일 이후로 입력하세요.");
    }
    var structure = repository.lockStructure(tenant, request.structureId());
    if (structure == null || (!structure.use() && (current == null || current.structureId() != request.structureId()))) {
      throw AssignmentProblem.invalid(List.of(new FieldError("structureId", "STRUCTURE_NOT_USABLE")));
    }
    boolean modeMatches = "HOURLY".equals(structure.payType()) ? "HOURLY".equals(request.inputMode())
        : "MONTHLY".equals(request.inputMode()) || (structure.annualInput() && "ANNUAL".equals(request.inputMode()));
    if (!modeMatches) throw AssignmentProblem.invalid(List.of(new FieldError("inputMode", "INPUT_MODE_MISMATCH")));

    // 2) 새 연결에만 활성 조건을 적용한다. 기존 항목 ID는 같은 행을 수정할 때 보존한다.
    var existing = current == null ? new HashMap<Long, Long>() : repository.itemIds(tenant, current.id());
    validateItems(tenant, request, existing.keySet());
    try {
      if (current == null) {
        long id = repository.insert(tenant, employee, request, 0);
        repository.saveItems(tenant, id, request.items(), new HashMap<>());
      } else if (request.startDate().isAfter(current.startDate())) {
        // 시작일 자체가 핵심 값에 포함되므로 뒤로 이동하면 새 행을 만든다.
        checkChanged(repository.close(tenant, current, request.startDate().minusDays(1)));
        // 새 행에도 버전을 이어가 이전 배정의 오래된 요청이 새 행을 덮지 못하게 한다.
        long id = repository.insert(tenant, employee, request, current.version() + 1);
        repository.saveItems(tenant, id, request.items(), new HashMap<>());
      } else {
        checkChanged(repository.update(tenant, current, request));
        repository.saveItems(tenant, current.id(), request.items(), existing);
      }
    } catch (DuplicateKeyException exception) {
      throw AssignmentProblem.versionConflict();
    }
  }

  /** 개인 항목의 체계 포함 여부와 해당 회사의 사용 상태를 검증한다. */
  private void validateItems(UUID tenant, AssignmentRequest request, Set<Long> existing) {
    if (request.items().isEmpty()) return;
    var structureItems = repository.structureItems(tenant, request.structureId());
    var elements = repository.lockElements(tenant, request.items().stream().map(AssignmentRequest.Item::elementId).toList());
    var errors = new ArrayList<FieldError>();
    for (int index = 0; index < request.items().size(); index++) {
      var item = request.items().get(index);
      Long id = item.elementId();
      String field = "items[" + index + "].elementId";
      if (!elements.containsKey(id) || (!elements.get(id) && !existing.contains(id))) {
        errors.add(new FieldError(field, "ELEMENT_NOT_USABLE"));
      } else if ("ADD".equals(item.action()) == structureItems.containsKey(id)) {
        errors.add(new FieldError(field, "INVALID_VALUE"));
      } else if ("EXCLUDE".equals(item.action()) && Boolean.TRUE.equals(structureItems.get(id))) {
        throw AssignmentProblem.badRequest("REQUIRED_ELEMENT_EXCLUDED", "체계의 필수 항목은 제외할 수 없습니다.");
      }
    }
    if (!errors.isEmpty()) throw AssignmentProblem.invalid(errors);
  }

  private void checkChanged(int affected) {
    if (affected != 1) throw AssignmentProblem.versionConflict();
  }
}

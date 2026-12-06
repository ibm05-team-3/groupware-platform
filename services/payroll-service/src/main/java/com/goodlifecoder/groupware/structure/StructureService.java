package com.goodlifecoder.groupware.structure;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** StructureController의 체계 요청을 처리하고, StructureRepository에 토큰의 테넌트를 전달한다. */
@Service
public class StructureService {
  private final StructureRepository repository;

  public StructureService(StructureRepository repository) {
    this.repository = repository;
  }

  /** 토큰 회사의 체계 목록과 현재 배정 수를 왼쪽 그리드 응답으로 전달한다. */
  public StructureView.Listing list(UUID tenant, Boolean use) {
    return new StructureView.Listing(repository.list(tenant, use));
  }

  /** 기본 설정과 항목을 상세 폼에 전달한다. 토큰 회사에 없는 체계는 404로 응답한다. */
  public StructureView detail(UUID tenant, long structureId) {
    return repository.find(tenant, structureId).orElseThrow(StructureProblem::notFound);
  }

  /** 폼과 새 항목을 한 트랜잭션으로 저장하고 상세를 다시 읽어 반환한다. */
  @Transactional
  public StructureView create(UUID tenant, StructureRequest request) {
    // 1) 폼과 새 항목의 소속·사용 상태를 저장 전에 검사한다. 실패하면 400을 반환한다.
    StructureValidation.save(request, false);
    validateNewElements(tenant, request.items(), Set.of());
    // 2) 같은 회사의 이름 중복은 DB가 차단하고, 항목은 새 체계 ID에 연결한다.
    long structureId;
    try {
      structureId = repository.insert(tenant, request);
    } catch (DuplicateKeyException exception) {
      throw StructureProblem.duplicateName();
    }
    for (var item : request.items()) repository.insertItem(tenant, structureId, item);
    return detail(tenant, structureId);
  }

  /**
   * 기존 체계의 저장 버전으로 폼과 전체 항목 목록을 교체한다.
   * 항목 하나라도 실패하면 폼과 버전까지 함께 롤백한다.
   */
  @Transactional
  public StructureView update(UUID tenant, long structureId, StructureRequest request) {
    // 1) 토큰 회사의 체계만 잠근다. 다른 회사의 행은 같은 404로 응답한다.
    int version = repository.lockVersion(tenant, structureId).orElseThrow(StructureProblem::notFound);
    StructureValidation.save(request, true);
    if (version != request.version()) throw StructureProblem.versionConflict();

    // 2) 새로 추가할 항목만 사용 상태를 검사한다. 비활성화된 기존 항목은 유지할 수 있다.
    var itemIds = repository.findItemIds(tenant, structureId);
    validateNewElements(tenant, request.items(), itemIds.keySet());

    // 3) 폼의 버전을 올린 뒤 항목을 비교 저장하고 화면용 상세를 다시 읽는다.
    try {
      if (repository.update(tenant, structureId, request) != 1) {
        throw StructureProblem.versionConflict();
      }
    } catch (DuplicateKeyException exception) {
      throw StructureProblem.duplicateName();
    }
    saveItems(tenant, structureId, request.items(), itemIds);
    return detail(tenant, structureId);
  }

  /** 토큰 회사의 체계를 잠그고 폼과 비활성 항목을 포함한 구성을 새 체계로 복사한다. */
  @Transactional
  public StructureView copy(UUID tenant, long structureId, String name) {
    // 1) 원본이 동시에 수정돼 기본 설정과 항목이 섞이지 않도록 같은 체계 잠금을 사용한다.
    repository.lockVersion(tenant, structureId).orElseThrow(StructureProblem::notFound);
    var nameError = StructureValidation.nameError(name);
    if (nameError != null) throw StructureProblem.invalid(List.of(nameError));

    // 2) 복사본은 이름 충돌을 검사해 만들고, 발급된 새 ID에 원본 항목을 연결한다.
    long copyId;
    try {
      copyId = repository.copy(tenant, structureId, name);
    } catch (DuplicateKeyException exception) {
      throw StructureProblem.duplicateName();
    }
    repository.copyItems(tenant, structureId, copyId);
    return detail(tenant, copyId);
  }

  /** 사용 이력이 없는 체계만 삭제한다. 참조 충돌 및 버전 충돌이면 항목 삭제까지 롤백한다. */
  @Transactional
  public void delete(UUID tenant, long structureId, Integer expectedVersion) {
    // 1) 체계를 잠근 뒤 화면 버전을 확인한다. 누락은 400, 다른 버전은 409로 응답한다.
    int version = repository.lockVersion(tenant, structureId).orElseThrow(StructureProblem::notFound);
    if (expectedVersion == null) {
      throw StructureProblem.invalid(List.of(new StructureProblem.FieldError("version", "REQUIRED")));
    }
    if (version != expectedVersion) throw StructureProblem.versionConflict();

    // 2) 배정·정산 참조가 없을 때 자식과 체계를 차례로 삭제한다. DB의 FK 충돌도 같은 409로 처리한다.
    if (repository.inUse(tenant, structureId)) throw StructureProblem.inUse();
    try {
      repository.deleteItems(tenant, structureId);
      if (repository.delete(tenant, structureId, expectedVersion) != 1) {
        throw StructureProblem.versionConflict();
      }
    } catch (DataIntegrityViolationException exception) {
      if (exception.getMostSpecificCause() instanceof SQLException sql
          && "23503".equals(sql.getSQLState())) {
        throw StructureProblem.inUse();
      }
      throw exception;
    }
  }

  /** 신규 elementId만 DB에서 잠그고 찾지 못한 항목의 요청 위치를 400 오류로 반환한다. */
  private void validateNewElements(UUID tenant, List<StructureRequest.Item> items, Set<Long> existing) {
    var newIds = items.stream().map(StructureRequest.Item::elementId)
        .filter(id -> !existing.contains(id)).toList();
    if (newIds.isEmpty()) return;
    var usable = new HashSet<>(repository.lockUsableElements(tenant, newIds));
    var errors = new ArrayList<StructureProblem.FieldError>();
    for (int index = 0; index < items.size(); index++) {
      Long id = items.get(index).elementId();
      if (!existing.contains(id) && !usable.contains(id)) {
        errors.add(new StructureProblem.FieldError("items[" + index + "].elementId", "ELEMENT_NOT_USABLE"));
      }
    }
    if (!errors.isEmpty()) throw StructureProblem.invalid(errors);
  }

  /** elementId가 같은 행은 ID를 보존해 수정하고, 새 행을 추가한 뒤 남은 예전 행을 삭제한다. */
  private void saveItems(
      UUID tenant, long structureId, List<StructureRequest.Item> items, Map<Long, Long> itemIds) {
    for (var item : items) {
      Long itemId = itemIds.remove(item.elementId());
      if (itemId == null) {
        repository.insertItem(tenant, structureId, item);
      } else {
        repository.updateItem(tenant, structureId, itemId, item);
      }
    }
    for (Long itemId : itemIds.values()) repository.deleteItem(tenant, structureId, itemId);
  }
}

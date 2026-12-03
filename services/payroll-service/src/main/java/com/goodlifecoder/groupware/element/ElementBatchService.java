package com.goodlifecoder.groupware.element;

import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Controller → 전체 검사 → 회사별 행 잠금/버전 확인 → 원자적 일괄 저장. 실패는 전부 rollback. */
@Service
public class ElementBatchService {
  private final ElementRepository repository;

  public ElementBatchService(ElementRepository repository) {
    this.repository = repository;
  }

  private static final Set<String> CALC =
      Set.of("FIXED", "HOURLY_X_HOURS", "ORDINARY_HOURLY_X_RATE", "PERCENT", "MANUAL", "SYSTEM");

  /** POST /payroll/elements/batch의 토큰 tenant와 변경 행 → 건수. SQL마다 회사와 버전을 조건으로 둔다. */
  @Transactional
  public Map<String, Integer> save(UUID tenant, ElementBatch batch) {
    validate(batch);
    var rows = batch.rows();
    Map<Long, ElementView> locked = new HashMap<>();
    rows.stream()
        .filter(r -> !"C".equals(r.rowStatus()))
        .map(ElementRow::id)
        .distinct()
        .sorted()
        .forEach(
            id -> {
              var value = repository.lock(tenant, id);
              if (value == null) throw new ElementProblem(404, "RESOURCE_NOT_FOUND");
              locked.put(id, value);
            });
    int created = 0, updated = 0, deleted = 0;
    for (var row : rows) {
      var old = locked.get(row.id());
      if (!"C".equals(row.rowStatus())) {
        if (!Objects.equals(row.version(), old.version()))
          throw new ElementProblem(409, "VERSION_CONFLICT");
        if (old.system()
            && ("D".equals(row.rowStatus())
                || !Objects.equals(old.code(), row.code())
                || !Objects.equals(old.kind(), row.kind())
                || !Objects.equals(old.calcType(), row.calcType())))
          throw new ElementProblem(409, "SYSTEM_ELEMENT_LOCKED");
      }
      var p = params(tenant, row);
      if ("D".equals(row.rowStatus())) {
        Boolean used =
            repository
                .jdbc()
                .queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM payroll_structure_items WHERE tenant_id=:tenant"
                        + " AND element_id=:id) OR EXISTS(SELECT 1 FROM payroll_run_line_items"
                        + " WHERE tenant_id=:tenant AND element_id=:id) OR EXISTS(SELECT 1 FROM"
                        + " payroll_assignment_items WHERE tenant_id=:tenant AND element_id=:id)",
                    p,
                    Boolean.class);
        if (Boolean.TRUE.equals(used)) throw new ElementProblem(409, "ELEMENT_IN_USE");
        // 기본/참조 항목은 위에서 막는다. 미사용 일반 항목만 실제 삭제해 코드를 다시 쓸 수 있게 한다.
        // 검사 이후 참조가 추가되는 경쟁도 FK가 최종 차단하며 업무 충돌로 바꾼다.
        try {
          int removed =
              repository
                  .jdbc()
                  .update(
                      "DELETE FROM payroll_elements WHERE tenant_id=:tenant AND id=:id AND"
                          + " version=:version",
                      p);
          if (removed == 0) throw new ElementProblem(409, "VERSION_CONFLICT");
        } catch (DataIntegrityViolationException exception) {
          throw new ElementProblem(409, "ELEMENT_IN_USE");
        }
        deleted++;
      } else {
        try {
          if ("C".equals(row.rowStatus())) {
            repository
                .jdbc()
                .update(
                    "INSERT INTO"
                        + " payroll_elements(tenant_id,code,name,kind,category,taxable_yn,nontax_code,nontax_limit,calc_type,calc_rate,formula_text,ordinary_wage_yn,system_yn,sort_order,remark,use_yn)"
                        + " VALUES(:tenant,:code,:name,:kind,:category,:taxable,:nontaxCode,:nontaxLimit,:calcType,:calcRate,:formulaText,:ordinaryWage,'N',:sortOrder,:remark,:use)",
                    p);
            created++;
          } else {
            if (repository
                    .jdbc()
                    .update(
                        "UPDATE payroll_elements SET"
                            + " code=:code,name=:name,kind=:kind,category=:category,taxable_yn=:taxable,nontax_code=:nontaxCode,nontax_limit=:nontaxLimit,calc_type=:calcType,calc_rate=:calcRate,formula_text=:formulaText,ordinary_wage_yn=:ordinaryWage,sort_order=:sortOrder,remark=:remark,use_yn=:use,version=version+1,updated_at=now()"
                            + " WHERE tenant_id=:tenant AND id=:id AND version=:version",
                        p)
                != 1) throw new ElementProblem(409, "VERSION_CONFLICT");
            updated++;
          }
        } catch (DataIntegrityViolationException e) {
          throw new ElementProblem(409, "DUPLICATE_CODE");
        }
      }
    }
    return Map.of("created", created, "updated", updated, "deleted", deleted);
  }

  /** 모든 행의 필수/enum/계산 조건을 먼저 수집해 rowIndex 기반 오류로 돌려준다. */
  private void validate(ElementBatch batch) {
    var errors = new ArrayList<Map<String, Object>>();
    if (batch == null || batch.rows() == null)
      throw ElementProblem.invalid(List.of(Map.of("field", "rows", "code", "REQUIRED")));
    Set<String> codes = new HashSet<>();
    Set<Long> ids = new HashSet<>();
    boolean duplicate = false;
    for (int i = 0; i < batch.rows().size(); i++) {
      var r = batch.rows().get(i);
      final int index = i;
      java.util.function.BiConsumer<String, String> fail =
          (field, code) -> errors.add(Map.of("rowIndex", index, "field", field, "code", code));
      if (r == null) {
        fail.accept("rows", "REQUIRED");
        continue;
      }
      if (r.rowStatus() == null || !Set.of("C", "U", "D").contains(r.rowStatus())) {
        fail.accept("rowStatus", "INVALID_VALUE");
        continue;
      }
      if (!"C".equals(r.rowStatus())) {
        if (r.id() == null) fail.accept("id", "REQUIRED");
        else if (!ids.add(r.id())) fail.accept("id", "INVALID_VALUE");
        if (r.version() == null) fail.accept("version", "REQUIRED");
        else if (r.version() < 0) fail.accept("version", "INVALID_VALUE");
      }
      if ("D".equals(r.rowStatus())) continue;
      String[] values = {r.code(), r.name(), r.kind(), r.category(), r.calcType()};
      String[] names = {"code", "name", "kind", "category", "calcType"};
      int[] lengths = {50, 100, 20, 30, 30};
      for (int j = 0; j < values.length; j++) {
        if (values[j] == null || values[j].isBlank()) fail.accept(names[j], "REQUIRED");
        else if (values[j].length() > lengths[j]) fail.accept(names[j], "INVALID_VALUE");
      }
      if (r.kind() != null && !Set.of("PAYMENT", "DEDUCTION").contains(r.kind()))
        fail.accept("kind", "INVALID_VALUE");
      if (r.category() != null
          && !("PAYMENT".equals(r.kind())
                  ? Set.of("FIXED", "HOURLY", "VARIABLE")
                  : Set.of("INSURANCE", "INCOME_TAX", "OTHER"))
              .contains(r.category())) fail.accept("category", "INVALID_VALUE");
      if (r.calcType() != null && !CALC.contains(r.calcType()))
        fail.accept("calcType", "INVALID_VALUE");
      if ("PAYMENT".equals(r.kind())
          && Boolean.FALSE.equals(r.taxable())
          && (r.nontaxCode() == null || r.nontaxCode().isBlank()))
        fail.accept("nontaxCode", "NONTAX_CODE_REQUIRED");
      if (r.nontaxCode() != null && !"MEAL".equals(r.nontaxCode()))
        fail.accept("nontaxCode", "INVALID_VALUE");
      if ("DEDUCTION".equals(r.kind()) && Boolean.TRUE.equals(r.taxable()))
        fail.accept("taxable", "INVALID_VALUE");
      if (Set.of("ORDINARY_HOURLY_X_RATE", "PERCENT").contains(Objects.toString(r.calcType(), ""))
          && r.calcRate() == null) fail.accept("calcRate", "CALC_RATE_REQUIRED");
      if (r.calcRate() != null
          && (r.calcRate().signum() < 0
              || r.calcRate().scale() > 4
              || r.calcRate().precision() - r.calcRate().scale() > 3))
        fail.accept("calcRate", "INVALID_VALUE");
      if (r.nontaxLimit() != null
          && (r.nontaxLimit().signum() < 0
              || r.nontaxLimit().stripTrailingZeros().scale() > 0
              || r.nontaxLimit().precision() - r.nontaxLimit().scale() > 15))
        fail.accept("nontaxLimit", "INVALID_VALUE");
      if (r.formulaText() != null && r.formulaText().length() > 255)
        fail.accept("formulaText", "INVALID_VALUE");
      if (r.remark() != null && r.remark().length() > 500) fail.accept("remark", "INVALID_VALUE");
      if (r.code() != null && !codes.add(r.code())) duplicate = true;
    }
    if (!errors.isEmpty()) throw ElementProblem.invalid(errors);
    if (duplicate) throw new ElementProblem(409, "DUPLICATE_CODE");
  }

  /** DTO의 허용 필드만 SQL 파라미터로 이동한다. system/tenant 입력은 참조할 곳이 없다. */
  private Map<String, Object> params(UUID tenant, ElementRow r) {
    Map<String, Object> p = new HashMap<>();
    p.put("tenant", tenant);
    p.put("id", r.id());
    p.put("version", r.version());
    p.put("code", r.code());
    p.put("name", r.name());
    p.put("kind", r.kind());
    p.put("category", r.category());
    p.put("taxable", (r.taxable() == null ? "PAYMENT".equals(r.kind()) : r.taxable()) ? "Y" : "N");
    p.put("nontaxCode", r.nontaxCode());
    p.put("nontaxLimit", r.nontaxLimit());
    p.put("calcType", r.calcType());
    p.put("calcRate", r.calcRate());
    p.put("formulaText", r.formulaText());
    p.put("ordinaryWage", Boolean.TRUE.equals(r.ordinaryWage()) ? "Y" : "N");
    p.put("sortOrder", r.sortOrder() == null ? 0 : r.sortOrder());
    p.put("remark", r.remark());
    p.put("use", Boolean.FALSE.equals(r.use()) ? "N" : "Y");
    return p;
  }
}

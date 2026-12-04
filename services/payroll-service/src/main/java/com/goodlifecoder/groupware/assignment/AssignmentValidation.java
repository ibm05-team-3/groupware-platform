package com.goodlifecoder.groupware.assignment;

import static com.goodlifecoder.groupware.assignment.AssignmentProblem.FieldError;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 배정 화면 필드와 개인 항목의 오류를 경로별로 수집한다. */
final class AssignmentValidation {
  private static final Set<String> MODES = Set.of("MONTHLY", "ANNUAL", "HOURLY");
  private static final Set<Integer> RATES = Set.of(80, 100, 120);

  private AssignmentValidation() {}

  /** 개인 저장과 일괄 배정의 공통 입력을 검사한다. */
  static void core(List<FieldError> errors, Long structureId, String mode, BigDecimal amount, LocalDate start) {
    required(errors, "structureId", structureId);
    if (mode == null || mode.isBlank()) errors.add(new FieldError("inputMode", "REQUIRED"));
    else if (!MODES.contains(mode)) errors.add(new FieldError("inputMode", "INVALID_VALUE"));
    if (amount == null) errors.add(new FieldError("baseAmount", "REQUIRED"));
    else if (invalidAmount(amount)) errors.add(new FieldError("baseAmount", "INVALID_VALUE"));
    required(errors, "startDate", start);
  }

  /** 현재 배정의 버전·세금·보험·개인 항목을 DB 변경 전에 검증한다. */
  static void save(AssignmentRequest request, boolean existing, boolean requireVersion) {
    var errors = new ArrayList<FieldError>();
    core(errors, request.structureId(), request.inputMode(), request.baseAmount(), request.startDate());
    if (existing && requireVersion) required(errors, "version", request.version());
    Integer family = request.taxFamilyCount();
    Integer child = request.taxChildCount();
    Integer rate = request.withholdingRate();
    if (family == null) errors.add(new FieldError("taxFamilyCount", "REQUIRED"));
    else if (family < 1 || family > Short.MAX_VALUE) errors.add(new FieldError("taxFamilyCount", "INVALID_VALUE"));
    if (child == null) errors.add(new FieldError("taxChildCount", "REQUIRED"));
    else if (child < 0 || child > Short.MAX_VALUE || (family != null && child >= family)) {
      errors.add(new FieldError("taxChildCount", "INVALID_VALUE"));
    }
    if (rate == null) errors.add(new FieldError("withholdingRate", "REQUIRED"));
    else if (!RATES.contains(rate)) errors.add(new FieldError("withholdingRate", "INVALID_VALUE"));
    if (request.insuranceLostDate() != null && request.insuranceAcquiredDate() != null
        && request.insuranceLostDate().isBefore(request.insuranceAcquiredDate())) {
      errors.add(new FieldError("insuranceLostDate", "INVALID_VALUE"));
    }
    if (request.remark() != null && (request.remark().codePointCount(0, request.remark().length()) > 500
        || request.remark().indexOf(0) >= 0)) errors.add(new FieldError("remark", "INVALID_VALUE"));

    if (request.items() == null) {
      errors.add(new FieldError("items", "REQUIRED"));
    } else {
      var ids = new HashSet<Long>();
      for (int index = 0; index < request.items().size(); index++) {
        var item = request.items().get(index);
        String field = "items[" + index + "]";
        if (item == null || item.elementId() == null) {
          errors.add(new FieldError(field + ".elementId", "REQUIRED"));
        } else if (!ids.add(item.elementId())) {
          errors.add(new FieldError(field + ".elementId", "INVALID_VALUE"));
        }
        if (item == null) continue;
        if ("ADD".equals(item.action())) {
          if (item.amount() == null || invalidAmount(item.amount())) {
            errors.add(new FieldError(field + ".amount", "INVALID_VALUE"));
          }
        } else if (!"EXCLUDE".equals(item.action())) {
          errors.add(new FieldError(field + ".action", "INVALID_VALUE"));
        }
      }
    }
    if (!errors.isEmpty()) throw AssignmentProblem.invalid(errors);
  }

  /** 저장과 미리보기에서 토큰 회사의 체계 사용 상태 및 입력 방식 계약을 같은 규칙으로 확인한다. */
  static void structure(AssignmentRequest request, AssignmentRepository.Structure structure, Long currentStructureId) {
    if (structure == null || (!structure.use() && !request.structureId().equals(currentStructureId))) {
      throw AssignmentProblem.invalid(List.of(new FieldError("structureId", "STRUCTURE_NOT_USABLE")));
    }
    boolean modeMatches = "HOURLY".equals(structure.payType()) ? "HOURLY".equals(request.inputMode())
        : "MONTHLY".equals(request.inputMode()) || (structure.annualInput() && "ANNUAL".equals(request.inputMode()));
    if (!modeMatches) throw AssignmentProblem.invalid(List.of(new FieldError("inputMode", "INPUT_MODE_MISMATCH")));
  }

  /** 개인 항목이 같은 회사에서 사용 가능하고 체계의 포함·필수 조건을 지키는지 확인한다. */
  static void items(AssignmentRequest request, Set<Long> existing, Map<Long, Boolean> structureItems,
      Map<Long, Boolean> elements) {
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

  private static void required(List<FieldError> errors, String field, Object value) {
    if (value == null) errors.add(new FieldError(field, "REQUIRED"));
  }

  private static boolean invalidAmount(BigDecimal amount) {
    var value = amount.stripTrailingZeros();
    return amount.signum() < 0 || value.scale() > 0 || (long) value.precision() - value.scale() > 15;
  }
}

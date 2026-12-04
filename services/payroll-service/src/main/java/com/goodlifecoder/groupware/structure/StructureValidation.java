package com.goodlifecoder.groupware.structure;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** StructureService가 DB에 쓰기 전에 폼과 항목의 입력 오류를 화면 필드 경로로 모은다. */
final class StructureValidation {
  private static final Set<String> PAY_TYPES = Set.of("MONTHLY", "HOURLY");
  private static final Set<String> ATTENDANCE_MODES = Set.of("LINKED", "MANUAL");
  private static final Pattern PAY_DAY = Pattern.compile(
      "(?:THIS_MONTH|NEXT_MONTH)_(?:0[1-9]|1[0-9]|2[0-8])");

  private StructureValidation() {}

  /** 기본 설정과 항목 값·중복을 검사한다. 수정에서만 version이 필수다. */
  static void save(StructureRequest request, boolean updating) {
    var errors = new ArrayList<StructureProblem.FieldError>();
    var nameError = nameError(request.name());
    if (nameError != null) errors.add(nameError);
    if (blank(request.payType())) {
      errors.add(new StructureProblem.FieldError("payType", "REQUIRED"));
    } else if (!PAY_TYPES.contains(request.payType())) {
      errors.add(new StructureProblem.FieldError("payType", "INVALID_VALUE"));
    }
    if (blank(request.payDayRule())) {
      errors.add(new StructureProblem.FieldError("payDayRule", "REQUIRED"));
    } else if (!PAY_DAY.matcher(request.payDayRule()).matches()) {
      errors.add(new StructureProblem.FieldError("payDayRule", "INVALID_VALUE"));
    }
    if (request.attendanceMode() != null && !ATTENDANCE_MODES.contains(request.attendanceMode())) {
      errors.add(new StructureProblem.FieldError("attendanceMode", "INVALID_VALUE"));
    }
    if (request.periodStartDay() != null
        && (request.periodStartDay() < 1 || request.periodStartDay() > 28)) {
      errors.add(new StructureProblem.FieldError("periodStartDay", "INVALID_VALUE"));
    }
    if (Boolean.TRUE.equals(request.annualInput()) && "HOURLY".equals(request.payType())) {
      errors.add(new StructureProblem.FieldError("annualInput", "INVALID_VALUE"));
    }
    if (invalidText(request.payslipFooter(), 500)) {
      errors.add(new StructureProblem.FieldError("payslipFooter", "INVALID_VALUE"));
    }
    if (invalidText(request.remark(), 500)) {
      errors.add(new StructureProblem.FieldError("remark", "INVALID_VALUE"));
    }
    if (updating && request.version() == null) {
      errors.add(new StructureProblem.FieldError("version", "REQUIRED"));
    }

    // 1) 전체 목록을 명시해야 항목 삭제 의도를 확인할 수 있다.
    if (request.items() == null) {
      errors.add(new StructureProblem.FieldError("items", "REQUIRED"));
      throw StructureProblem.invalid(errors);
    }

    // 2) 항목 ID를 입력 순서로 검사해 화면이 해당 줄에 오류를 표시할 수 있게 한다.
    var elements = new HashSet<Long>();
    for (int index = 0; index < request.items().size(); index++) {
      var item = request.items().get(index);
      String field = "items[" + index + "]";
      if (item == null || item.elementId() == null) {
        errors.add(new StructureProblem.FieldError(field + ".elementId", "REQUIRED"));
      } else if (!elements.add(item.elementId())) {
        errors.add(new StructureProblem.FieldError(field + ".elementId", "DUPLICATE_ELEMENT"));
      }
      if (item == null) continue;

      // 3) 기존 SQL의 숫자 정밀도를 넘거나 음수이면 데이터가 반올림되기 전에 거절한다.
      if (invalidNumber(item.defaultAmount(), 15, 0)) {
        errors.add(new StructureProblem.FieldError(field + ".defaultAmount", "INVALID_VALUE"));
      }
      if (invalidNumber(item.defaultRate(), 3, 4)) {
        errors.add(new StructureProblem.FieldError(field + ".defaultRate", "INVALID_VALUE"));
      }
    }
    if (!errors.isEmpty()) throw StructureProblem.invalid(errors);
  }

  /** 생성·수정·복사에서 동일한 체계명 규칙을 사용한다. */
  static StructureProblem.FieldError nameError(String name) {
    if (blank(name)) return new StructureProblem.FieldError("name", "REQUIRED");
    return invalidText(name, 100) ? new StructureProblem.FieldError("name", "INVALID_VALUE") : null;
  }

  /** DB VARCHAR의 문자 수와 PostgreSQL에 저장할 수 없는 널 문자를 확인한다. */
  private static boolean invalidText(String value, int max) {
    return value != null && (value.codePointCount(0, value.length()) > max || value.indexOf(0) >= 0);
  }

  /** 입력이 없거나 공백만 있으면 폼 필수값이 비어 있는 것으로 본다. */
  private static boolean blank(String value) {
    return value == null || value.isBlank();
  }

  /** PostgreSQL 컬럼의 정수 자릿수·소수 자릿수에 입력값을 정확히 저장할 수 있는지 확인한다. */
  private static boolean invalidNumber(BigDecimal value, int integerDigits, int fractionDigits) {
    if (value == null) return false;
    var normalized = value.stripTrailingZeros();
    return normalized.signum() < 0
        || normalized.scale() > fractionDigits
        || (long) normalized.precision() - normalized.scale() > integerDigits;
  }
}

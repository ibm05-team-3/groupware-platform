package com.goodlifecoder.groupware.run;

import static com.goodlifecoder.groupware.run.RunData.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** 단계별 그리드에서 허용하는 필드와 근태 숫자 규칙을 보장한다. 엑셀도 같은 숫자 판정을 쓴다. */
final class RunValidation {
  static final List<String> ATTENDANCE_FIELDS = List.of("workDays", "workHours", "overtimeHours", "nightHours", "holidayHours");
  private static final Set<String> ROW_IDENTITY = Set.of("rowStatus", "id", "version");

  private RunValidation() {}

  static UUID actor(String subject) {
    try {
      return UUID.fromString(subject);
    } catch (IllegalArgumentException | NullPointerException error) {
      throw new AccessDeniedException("검증된 사용자 식별자가 필요합니다.");
    }
  }

  static void writable(Run run) {
    if (run.status() == Step.CONFIRMED || run.status() == Step.SENT) {
      throw RunProblem.conflict("RUN_ALREADY_CONFIRMED", "확정된 급여 정산입니다.");
    }
  }

  static void stage(Run run, Step expected) {
    if (run.status() != expected) throw stepLocked();
  }

  /** 근태 조회 전과 저장 잠금 후 같은 순서로 확정 여부, 정산 구분, 단계를 확인한다. */
  static void attendanceImport(Run run) {
    writable(run);
    if (run.policy().extra()) {
      throw RunProblem.conflict("NOT_SUPPORTED_FOR_EXTRA", "추가 급여에는 근태 반영 단계가 없습니다.");
    }
    stage(run, Step.ATTENDANCE);
  }

  static RunProblem stepLocked() {
    return RunProblem.conflict("STEP_LOCKED", "현재 단계에서는 이 값을 변경할 수 없습니다.");
  }

  static RunProblem order() {
    return RunProblem.conflict("STEP_ORDER_INVALID", "정산 단계 순서를 확인하세요.");
  }

  static Step parseStep(String value) {
    try { return Step.valueOf(value); }
    catch (IllegalArgumentException e) { throw order(); }
  }

  static void runVersion(Run run, Integer version) {
    if (version == null) throw RunProblem.invalid("version", "REQUIRED");
    if (version != run.version()) throw RunProblem.version();
  }

  static String reason(String value, boolean required) {
    if (required && (value == null || value.isBlank())) {
      throw RunProblem.bad("REASON_REQUIRED", "사유를 입력하세요.");
    }
    if (invalidText(value, 500)) throw RunProblem.invalid("reason", "INVALID_VALUE");
    return value;
  }

  /** 전송된 null도 필드로 본다. 다른 단계의 셀이 섞이면 자료 일부를 버리지 않고 요청을 거절한다. */
  static void fields(ObjectNode row, Step step) {
    Set<String> stageFields = switch (step) {
      case TARGET -> Set.of("included", "excludeReason");
      case ATTENDANCE -> Set.copyOf(ATTENDANCE_FIELDS);
      case REVIEW -> Set.of("items");
      default -> throw stepLocked();
    };
    for (String name : row.propertyNames()) {
      if (!ROW_IDENTITY.contains(name) && !stageFields.contains(name)) throw stepLocked();
    }
  }

  static boolean invalidText(String value, int max) {
    return value != null && (value.codePointCount(0, value.length()) > max || value.indexOf(0) >= 0);
  }

  static String truncate(String value, int limit) {
    return value == null || value.codePointCount(0, value.length()) <= limit ? value
        : value.substring(0, value.offsetByCodePoints(0, limit));
  }

  static boolean invalidAttendance(BigDecimal value, int field) {
    return value != null && (value.signum() < 0 || value.compareTo(BigDecimal.valueOf(field == 0 ? 31 : 744)) > 0
        || value.stripTrailingZeros().scale() > 2);
  }

  static Attendance attendance(ObjectNode row, Attendance old, int index) {
    BigDecimal[] values = {old.workDays(), old.workHours(), old.overtimeHours(), old.nightHours(), old.holidayHours()};
    for (int i = 0; i < values.length; i++) {
      String field = ATTENDANCE_FIELDS.get(i);
      JsonNode cell = row.get(field);
      if (cell == null) continue;
      if (!cell.isNull() && !cell.isNumber()) throw row(index, field, "INVALID_VALUE");
      values[i] = cell.isNull() ? null : cell.decimalValue();
      if (invalidAttendance(values[i], i)) throw row(index, field, "INVALID_VALUE");
    }
    return new Attendance(values[0], values[1], values[2], values[3], values[4]);
  }

  static long requiredLong(JsonNode row, String field, int index) {
    var value = row.get(field);
    if (value == null || value.isNull()) throw row(index, field, "REQUIRED");
    if (!value.isIntegralNumber() || !value.canConvertToLong()) throw row(index, field, "INVALID_VALUE");
    return value.longValue();
  }

  static RunProblem row(int index, String field, String code) {
    return RunProblem.invalid(List.of(new RunProblem.FieldError(index, field, code)));
  }
}

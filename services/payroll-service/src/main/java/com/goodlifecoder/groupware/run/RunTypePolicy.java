package com.goodlifecoder.groupware.run;

import static com.goodlifecoder.groupware.run.RunData.Step.*;

import com.goodlifecoder.groupware.run.RunData.Step;
import java.util.List;
import java.util.Map;

/** 생성·조회·편집이 공유하는 종류별 단계와 공제 구성이다. 추가 지급은 근태가 아니라 담당자 입력을 쓴다. */
enum RunTypePolicy {
  REGULAR(List.of(TARGET, ATTENDANCE, REVIEW, CONFIRMED, SENT), List.of()),
  EXTRA(List.of(TARGET, REVIEW, CONFIRMED, SENT),
      List.of("EMPLOYMENT_INSURANCE", "INCOME_TAX", "LOCAL_INCOME_TAX"));

  private static final Map<String, String> EXTRA_NAMES = Map.of("BONUS", "상여", "INCENTIVE", "성과급", "RETRO", "소급");
  final List<String> deductionCodes;
  private final List<Step> steps;

  RunTypePolicy(List<Step> steps, List<String> deductionCodes) {
    this.steps = steps;
    this.deductionCodes = deductionCodes;
  }

  static RunTypePolicy from(String type) {
    if (type == null) throw RunProblem.invalid("runType", "REQUIRED");
    try { return valueOf(type); }
    catch (IllegalArgumentException failure) { throw RunProblem.invalid("runType", "INVALID_VALUE"); }
  }

  boolean extra() { return this == EXTRA; }

  String name(String kind) {
    if (!extra()) return "정기 급여";
    return kind == null ? null : EXTRA_NAMES.get(kind);
  }

  /** 잠금은 현재 단계, 해제는 이전 단계의 잠금을 지정한다. 확정은 별도 API에서 수행한다. */
  Step move(Step current, Step requested, boolean locking) {
    int index = steps.indexOf(current);
    if (index < 0 || current == CONFIRMED || current == SENT) throw RunValidation.order();
    if (locking && requested == current && current != REVIEW) return steps.get(index + 1);
    if (!locking && index > 0 && requested == steps.get(index - 1)) return requested;
    throw RunValidation.order();
  }
}

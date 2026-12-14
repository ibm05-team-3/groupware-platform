package com.goodlifecoder.groupware.attendance;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 정산 근태 가져오기 → 사용자 토큰의 회사에 속한 직원별 기간 합계를 조회한다. */
public interface AttendanceQueryPort {
  /** 양 끝을 포함한 정산 기간과 직원 ID → 집계가 있는 직원만 ID별로 반환한다. 조회 실패는 ProblemDetail을 전달한다. */
  Map<Long, Summary> periodSummaries(LocalDate from, LocalDate to, List<Long> employeeIds);

  /** 근태 응답 중 급여가 덮어쓰는 네 값만 읽는다. 야간 등 다른 필드는 무시한다. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  record Summary(long employeeId, BigDecimal workDays, BigDecimal workHours,
      BigDecimal overtimeHours, BigDecimal holidayHours) {}
}

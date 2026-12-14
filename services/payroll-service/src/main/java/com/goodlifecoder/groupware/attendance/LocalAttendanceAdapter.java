package com.goodlifecoder.groupware.attendance;

import com.goodlifecoder.groupware.security.TenantContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 로컬 정산 화면·Bruno → 테스트 회사 안에서만 고정 근태를 제공한다. */
@Component
@Profile("local & !prod & !production")
@ConditionalOnProperty(name = "payroll.attendance.source", havingValue = "local")
public class LocalAttendanceAdapter implements AttendanceQueryPort {
  private static final UUID TEST_TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final List<Summary> SUMMARIES = List.of(
      summary(1001, 21, "168.00", "10.50", "0.00"),
      summary(1002, 20, "160.00", "3.25", "8.00"),
      summary(1004, 18, "144.00", "2.00", "0.00"),
      summary(1005, 19, "152.00", "0.00", "0.00"),
      summary(1006, 15, "120.00", "0.00", "0.00"));

  /** 테스트 토큰의 회사와 요청 ID를 교차 확인한다. 1003번은 합계가 없어 누락 안내를 재현한다. */
  @Override
  public Map<Long, Summary> periodSummaries(LocalDate from, LocalDate to, List<Long> employeeIds) {
    if (!TEST_TENANT.equals(TenantContext.current().tenantId())) return Map.of();
    return SUMMARIES.stream().filter(summary -> employeeIds.contains(summary.employeeId()))
        .collect(Collectors.toUnmodifiableMap(Summary::employeeId, Function.identity()));
  }

  private static Summary summary(long employeeId, int days, String hours, String overtime, String holiday) {
    return new Summary(employeeId, BigDecimal.valueOf(days), new BigDecimal(hours),
        new BigDecimal(overtime), new BigDecimal(holiday));
  }
}

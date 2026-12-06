package com.goodlifecoder.groupware.leave;

import com.goodlifecoder.groupware.common.client.HrClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/* 연차 = 입사일 기준 1년. 부여는 저장하지 않고 조회 때 계산 */
@Service
@RequiredArgsConstructor
public class LeaveService {

    private static final Set<LeaveType> DEDUCT = EnumSet.of(LeaveType.ANNUAL, LeaveType.HALF_AM, LeaveType.HALF_PM);

    private final LeaveRepository leaves;
    private final HrClient hrClient;
    private final Clock clock;

    public LeaveBalance myBalance(UUID tenantId) {
        HrClient.Employee me = hrClient.me();
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of("Asia/Seoul")));
        LocalDate from = me.hireDate().plusYears(ChronoUnit.YEARS.between(me.hireDate(), today)); // 최근 입사기념일
        LocalDate to = from.plusYears(1).minusDays(1);

        int granted = LeaveCalculator.granted(me.hireDate(), today);
        BigDecimal used = leaves.sumDays(tenantId, me.id(), DEDUCT, from, to);
        var history = leaves.findByTenantIdAndEmpIdAndStartDateBetweenOrderByStartDate(tenantId, me.id(), from, to)
                .stream().map(LeaveBalance.Item::from).toList();
        return new LeaveBalance(from, to, granted, used, BigDecimal.valueOf(granted).subtract(used), history);
    }
}

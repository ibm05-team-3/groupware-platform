package com.goodlifecoder.groupware.leave;

import com.goodlifecoder.groupware.common.client.HrClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static java.util.stream.Collectors.toMap;

/* 연차 = 입사일 기준 1년. 부여는 저장하지 않고 조회 때 계산 */
@Service
@RequiredArgsConstructor
public class LeaveService {

    private static final Set<LeaveType> DEDUCT = EnumSet.of(LeaveType.ANNUAL, LeaveType.HALF_AM, LeaveType.HALF_PM);
    private static final Set<LeaveType> HALF = EnumSet.of(LeaveType.HALF_AM,LeaveType.HALF_PM);


    private final LeaveRepository leaves;
    private final HrClient hrClient;
    private final Clock clock;


    public LeaveToday today (UUID tenantId, boolean withNames){
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of("Asia/Seoul")));
        List<LeaveRecord> full = leaves.findByTenantIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(tenantId, today, today )
                .stream().filter(l -> !HALF.contains(l.getLeaveType())).toList();
        if (!withNames) return new LeaveToday(today, full.size(), null);
        if (full.isEmpty()) return new LeaveToday(today, 0, List.of());

        Map<Long,String> names = hrClient.byIds(full.stream().map(LeaveRecord::getEmpId).toList())
                .content().stream().collect(toMap(HrClient.Employee::id, HrClient.Employee::name));
        return new LeaveToday(today, full.size(), full.stream()
                .map(l -> new LeaveToday.Person(l.getEmpId(), names.get(l.getEmpId()), l.getLeaveType().getLabel()))
                .toList());

    }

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

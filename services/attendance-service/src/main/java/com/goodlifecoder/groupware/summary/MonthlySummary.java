package com.goodlifecoder.groupware.summary;

import java.math.BigDecimal;

/* 급여 근태 양식(근무일·근무시간·연장·야간·휴일)과 같은 이름. 시간 단위, 소수 둘째 자리 */
public record MonthlySummary(Long employeeId, BigDecimal workDays, BigDecimal workHours,
                             BigDecimal overtimeHours, BigDecimal nightHours, BigDecimal holidayHours) {}

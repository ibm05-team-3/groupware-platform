package com.goodlifecoder.groupware.leave;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/* 부여 - 사용 = 잔여, 사용내역은 차감 안 되는 병가·경조사도 포함 */
public record LeaveBalance(LocalDate from, LocalDate to, int granted, BigDecimal used,
                           BigDecimal remaining, List<Item> history) {

    public record Item(LocalDate startDate, LocalDate endDate, String leaveType, BigDecimal days) {
        static Item from(LeaveRecord l) {
            return new Item(l.getStartDate(), l.getEndDate(), l.getLeaveType().getLabel(), l.getDays());
        }
    }
}

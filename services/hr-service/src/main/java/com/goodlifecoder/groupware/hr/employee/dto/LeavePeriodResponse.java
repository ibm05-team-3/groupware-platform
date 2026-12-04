package com.goodlifecoder.groupware.hr.employee.dto;

import java.time.LocalDate;

/** 휴직 기간. endDate = 복직일 전날(또는 퇴사일), 아직 휴직 중이면 null */
public record LeavePeriodResponse(LocalDate startDate, LocalDate endDate) {

    /** [from, to] 와 겹치는지. from·to 가 없으면 그쪽은 제한 없음 */
    public boolean overlaps(LocalDate from, LocalDate to) {
        return (to == null || !startDate.isAfter(to)) && (from == null || endDate == null || !endDate.isBefore(from));
    }

    public boolean contains(LocalDate date) {
        return overlaps(date, date);
    }
}

package com.goodlifecoder.groupware.leave;

import java.time.LocalDate;
import java.util.List;

/*오늘 종일 휴가자(반차 제외). people은 attendance:getDashboard가 있을때만 없으면 null*/
public record LeaveToday(LocalDate date, int count, List<Person> people) {
    public record Person(Long empId, String name, String leavetype){}
}

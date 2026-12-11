package com.goodlifecoder.groupware.calendar;

import com.goodlifecoder.groupware.attendancerecord.AttendanceRecord;
import com.goodlifecoder.groupware.attendancerecord.RecordRepository;
import com.goodlifecoder.groupware.attendancerecord.Status;
import com.goodlifecoder.groupware.common.client.HrClient;
import com.goodlifecoder.groupware.holiday.CompanyHoliday;
import com.goodlifecoder.groupware.holiday.HolidayRepository;
import com.goodlifecoder.groupware.leave.LeaveRecord;
import com.goodlifecoder.groupware.leave.LeaveRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cglib.core.Local;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/* 월 달력 = 근태 기록 + 휴일 + 휴가 */
@Service
@RequiredArgsConstructor
public class CalendarService {

    private final RecordRepository records;
    private final HolidayRepository holidays;
    private final LeaveRepository leaves;
    private final HrClient hrClient;

    // empId의 한달 기록
    public List<DayResponse> findByMonth(UUID tenantId, YearMonth month) {
        Long empId = hrClient.myEmpId();
        LocalDate from = month.atDay(1), to = month.atEndOfMonth();

        Map<LocalDate, AttendanceRecord> recMap = new HashMap<>();
        for (AttendanceRecord r : records.findByTenantIdAndEmpIdAndWorkDateBetween(tenantId, empId, from, to))
            recMap.put(r.getWorkDate(), r);

        Map<LocalDate, CompanyHoliday> holMap = new HashMap<>();
        for (CompanyHoliday h : holidays.findByTenantIdAndHolidayDateBetweenOrderByHolidayDate(tenantId, from, to))
            holMap.put(h.getHolidayDate(), h);

        // 휴가 기간을 하루씩 펼침
        Map<LocalDate, String> leaveMap = new HashMap<>();
        for (LeaveRecord l : leaves.findByTenantIdAndEmpIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(tenantId, empId, to, from))
            l.getStartDate().datesUntil(l.getEndDate().plusDays(1)).forEach(d -> leaveMap.put(d, l.getLeaveType().getLabel()));

        List<DayResponse> days = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1))
            days.add(DayResponse.of(d, recMap.get(d), holMap.get(d), leaveMap.get(d)));
        return days;
    }

    // tenantId의 직원들의 한달기록
    public List<EmpMonth> findAllByMonth(UUID tenantId, YearMonth month){
        LocalDate from = month.atDay(1), to = month.atEndOfMonth();

        //회사 휴일기록
        Map<LocalDate, CompanyHoliday> holMap = new HashMap<>();
        for (CompanyHoliday h : holidays.findByTenantIdAndHolidayDateBetweenOrderByHolidayDate(tenantId, from, to))
            //휴일 같은건 두건이면 나중것을 덮어씀
            holMap.put(h.getHolidayDate(),h);
        //근태기록 empId -> 해당 날짜-> 근태기록
        Map<Long, Map<LocalDate, AttendanceRecord>> recMap = new HashMap<>();
        for (AttendanceRecord r: records.findByTenantIdAndWorkDateBetween(tenantId, from, to))
            // computeIfAbsent: 이 직원의 안쪽 Map이 없으면 새 HashMap을 만들어 넣고, 있으면 그대로 꺼냄
            // 꺼낸 안쪽 Map에 (근무일 → 기록)을 저장(돌려받은 (키,벨류)에 이어서 값을 저장)
            recMap.computeIfAbsent(r.getEmpId(), k -> new HashMap<>()).put(r.getWorkDate(),r);

        //empId -> 해당날짜 -> 휴가 라벨
        Map<Long, Map<LocalDate, String>> leaveMap = new HashMap<>();
        for(LeaveRecord lr : leaves.findByTenantIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(tenantId,to,from))
            // datesUntil는 enddate(미포함)이라서 하루추가 .plusDays(1)
            lr.getStartDate().datesUntil(lr.getEndDate().plusDays(1))
            // 그 기간의 날짜마다 leaveMap[직원ID][날짜] = 휴가 라벨(enum의 getLabel)
                    .forEach(d -> leaveMap.computeIfAbsent(lr.getEmpId(), k -> new HashMap<>()).put(d,lr.getLeaveType().getLabel()));

        //직원별로 조립 - 위에서 기록이 없는 직원도 불러온다.
        List<EmpMonth> result = new ArrayList<>();

        for (HrClient.Employee e : hrClient.employeesIn(from, to)) {
            List<DayResponse> days = new ArrayList<>();
            for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1))
                days.add(DayResponse.of(d, recMap.getOrDefault(e.id(), Map.of()).get(d), holMap.get(d),
                        leaveMap.getOrDefault(e.id(), Map.of()).get(d)));
            result.add(new EmpMonth(e.id(), e.name(), e.departmentName(), days));
        }
        return result;
    }
    public List<EmpDay> findAllByStatus (UUID tenantId, YearMonth month, Status status){
        return findAllByMonth(tenantId, month).stream()
                .flatMap(e -> e.days().stream().filter(d -> d.status() == status)
                        .map(d -> new EmpDay(e.empId(), e.name(), e.departmentName(), d.date(), d.status(),d.clockInAt(),d.clockOutAt())))
                .toList();

    }

}

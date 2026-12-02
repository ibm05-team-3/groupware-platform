package com.goodlifecoder.groupware.attendancerecord;

import com.goodlifecoder.groupware.common.client.HrClient;
import com.goodlifecoder.groupware.holiday.CompanyHoliday;
import com.goodlifecoder.groupware.security.entity.TokenUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/attendance")
public class recordController {

    private final recordService service;
    private final HrClient hrClient;

    @PostMapping("/clock-in")
    @ResponseStatus(HttpStatus.CREATED)
    public RecordResponse clockIn(@AuthenticationPrincipal TokenUser user) {
        return RecordResponse.from(service.clockIn(user.requireTenantId()));
    }

    @PostMapping("/clock-out")
    public RecordResponse clockOut(@AuthenticationPrincipal TokenUser user) {
        return RecordResponse.from(service.clockOut(user.requireTenantId()));
    }

    @GetMapping("/records/me")
    public List<DayResponse> myMonth(@AuthenticationPrincipal TokenUser user, @RequestParam YearMonth month){

        return service.findByMonth(user.requireTenantId(), month);
    }

    public record RecordResponse(Long id, LocalDate workDate, OffsetDateTime clockInAt,
                                 OffsetDateTime clockOutAt, Status status) {
        static RecordResponse from(AttendanceRecord r) {
            return new RecordResponse(r.getId(), r.getWorkDate(), r.getClockInAt(), r.getClockOutAt(), r.getStatus());
        }
    }

}

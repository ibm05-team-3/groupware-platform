package com.goodlifecoder.groupware.attendancerecord;

import com.goodlifecoder.groupware.security.entity.TokenUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@RestController
@RequiredArgsConstructor
@RequestMapping("/attendance")
public class recordController {

    private final recordService service;

    @PostMapping("/clock-in")
    @ResponseStatus(HttpStatus.CREATED)
    public RecordResponse clockIn(@AuthenticationPrincipal TokenUser user) {
        return RecordResponse.from(service.clockIn(user.requireTenantId()));
    }

    @PostMapping("/clock-out")
    public RecordResponse clockOut(@AuthenticationPrincipal TokenUser user) {
        return RecordResponse.from(service.clockOut(user.requireTenantId()));
    }

    public record RecordResponse(Long id, LocalDate workDate, OffsetDateTime clockInAt,
                                 OffsetDateTime clockOutAt, Status status) {
        static RecordResponse from(AttendanceRecord r) {
            return new RecordResponse(r.getId(), r.getWorkDate(), r.getClockInAt(), r.getClockOutAt(), r.getStatus());
        }
    }
}

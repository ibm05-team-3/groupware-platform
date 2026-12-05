package com.goodlifecoder.groupware.attendancerecord;

import com.goodlifecoder.groupware.security.entity.TokenUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;


@RestController
@RequiredArgsConstructor
@RequestMapping("/attendance")
public class RecordController {

    private final RecordService service;

    @PostMapping("/clock-in")
    @ResponseStatus(HttpStatus.CREATED)
    public RecordResponse clockIn(@AuthenticationPrincipal TokenUser user) {
        return RecordResponse.from(service.clockIn(user.requireTenantId()));
    }

    @PostMapping("/clock-out")
    public RecordResponse clockOut(@AuthenticationPrincipal TokenUser user) {
        return RecordResponse.from(service.clockOut(user.requireTenantId()));
    }
}

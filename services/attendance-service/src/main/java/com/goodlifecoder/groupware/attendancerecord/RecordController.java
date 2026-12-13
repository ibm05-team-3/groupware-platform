package com.goodlifecoder.groupware.attendancerecord;

import com.goodlifecoder.groupware.security.entity.TokenUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;


@RestController
@RequiredArgsConstructor
@RequestMapping("/attendance")
public class RecordController {

    private final RecordService service;

    @PostMapping("/clock-in")
    @PreAuthorize("@perm.has(authentication, 'clockIn')")
    @ResponseStatus(HttpStatus.CREATED)
    public RecordResponse clockIn(@AuthenticationPrincipal TokenUser user) {
        return RecordResponse.from(service.clockIn(user.requireTenantId()));
    }

    @PostMapping("/clock-out")
    @PreAuthorize("@perm.has(authentication, 'clockOut')")
    public RecordResponse clockOut(@AuthenticationPrincipal TokenUser user) {
        return RecordResponse.from(service.clockOut(user.requireTenantId()));
    }

    @PatchMapping("/records/{id}")
    @PreAuthorize("@perm.has(authentication, 'editRecord')")
    public RecordResponse correct(@AuthenticationPrincipal TokenUser user, @PathVariable Long id,
                                  @Valid @RequestBody CorrectRequest req) {
        return RecordResponse.from(service.correct(user.requireTenantId(), id, req, user.userId()));
    }
}

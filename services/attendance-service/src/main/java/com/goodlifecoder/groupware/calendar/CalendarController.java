package com.goodlifecoder.groupware.calendar;

import com.goodlifecoder.groupware.security.entity.TokenUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.YearMonth;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/attendance")
public class CalendarController {

    private final CalendarService service;

    @GetMapping("/records/me")
    public List<DayResponse> myMonth(@AuthenticationPrincipal TokenUser user, @RequestParam YearMonth month) {
        return service.findByMonth(user.requireTenantId(), month);
    }
    @GetMapping("/records")
    @PreAuthorize("@perm.has(authentication, 'getCalendar')")
    public List<EmpMonth> allMonth (@AuthenticationPrincipal TokenUser user,@RequestParam YearMonth month){
        return  service.findAllByMonth(user.requireTenantId(),month);
    }
}

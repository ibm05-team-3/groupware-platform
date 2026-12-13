package com.goodlifecoder.groupware.dashboard;

import com.goodlifecoder.groupware.security.entity.TokenUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/attendance/dashboard")
public class DashboardController {

    private final DashboardService service;

    @GetMapping("/today")
    @PreAuthorize("@perm.has(authentication, 'getDashboard')")
    public DashboardToday today(@AuthenticationPrincipal TokenUser user) {
        return service.today(user.requireTenantId());
    }
}
package com.goodlifecoder.groupware.leave;

import com.goodlifecoder.groupware.security.entity.TokenUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/attendance/leaves")
public class LeaveController {

    private final LeaveService service;

    @GetMapping("/me")
    public LeaveBalance myBalance(@AuthenticationPrincipal TokenUser user) {
        return service.myBalance(user.requireTenantId());
    }
}

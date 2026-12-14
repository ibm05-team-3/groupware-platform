package com.goodlifecoder.groupware.leave;

import com.goodlifecoder.groupware.security.entity.TokenUser;
import com.goodlifecoder.groupware.security.permission.PermissionChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/attendance/leaves")
public class LeaveController {

    private final LeaveService service;
    private final PermissionChecker perm;

    @GetMapping("/me")
    @PreAuthorize("@perm.has(authentication, 'getMyLeave')")
    public LeaveBalance myBalance(@AuthenticationPrincipal TokenUser user) {
        return service.myBalance(user.requireTenantId());
    }

    @GetMapping("/today")
    @PreAuthorize("@perm.has(authentication, 'getMyLeave') or @perm.has(authentication, 'getDashboard')")
    public LeaveToday today(@AuthenticationPrincipal TokenUser user, Authentication auth){
        return service.today(user.requireTenantId(), perm.has(auth,"getDashboard"));
    }

}

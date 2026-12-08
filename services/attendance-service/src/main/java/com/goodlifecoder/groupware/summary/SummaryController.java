package com.goodlifecoder.groupware.summary;

import com.goodlifecoder.groupware.security.entity.TokenUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.YearMonth;
import java.util.List;

// 급여 서비스 전용. 게이트웨이가 internal 경로를 막아서 외부에서는 못 부른다
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/attendance")
public class SummaryController {

    private final SummaryService service;

    @GetMapping("/monthly-summaries")
    public List<MonthlySummary> monthly(@AuthenticationPrincipal TokenUser user, @RequestParam YearMonth month) {
        return service.monthly(user.requireTenantId(), month);
    }
}

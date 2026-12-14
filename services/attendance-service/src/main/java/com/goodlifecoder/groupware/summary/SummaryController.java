package com.goodlifecoder.groupware.summary;

import com.goodlifecoder.groupware.security.entity.TokenUser;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;

// 급여 서비스 전용. 게이트웨이가 internal 경로를 막아서 외부에서는 못 부른다
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/attendance")
public class SummaryController {

    private final SummaryService service;

    @GetMapping("/period-summaries")
    public List<PeriodSummary> period(@AuthenticationPrincipal TokenUser user,
                                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                      @RequestParam List<Long> employeeIds) {
        if (from.isAfter(to)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from이 to보다 늦습니다");
        if (employeeIds.size() > 200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "employeeIds는 최대 200개입니다");
        return service.period(user.requireTenantId(), from, to, employeeIds);
    }
}

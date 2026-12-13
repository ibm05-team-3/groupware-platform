package com.goodlifecoder.groupware.holiday;


import com.goodlifecoder.groupware.security.entity.TokenUser;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/attendance")
public class HolidayController {

    private final HolidayRepository holidays;
    /** 키 없는 공개 공휴일 JSON (우주항공청 월력요항 기반). 형식: {"2026-01-01": ["1월 1일"], ...} */
    private final RestClient publicHolidays = RestClient.create("https://holidays.hyunbin.page");

    @PostMapping("/holidays")
    @PreAuthorize("@perm.has(authentication, 'saveHolidays')")
    @ResponseStatus(HttpStatus.CREATED)
    public CompanyHoliday create (@AuthenticationPrincipal TokenUser user, @RequestBody HolidayRequest req){
        UUID tenant= user.requireTenantId();
        if (holidays.existsByTenantIdAndHolidayDate(tenant,req.date()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 등록된 휴일입니다.");
        return holidays.save(new CompanyHoliday(req.date(),tenant,req.name(),req.type()));
    }

    @GetMapping("/holidays")
    @PreAuthorize("@perm.has(authentication, 'listHolidays')")
    public List<CompanyHoliday> list(@AuthenticationPrincipal TokenUser user, @RequestParam int year ){

        return holidays.findByTenantIdAndHolidayDateBetweenOrderByHolidayDate(
                user.requireTenantId(),LocalDate.of(year,1,1), LocalDate.of(year,12,31));
    }


    /** 공휴일 불러오기: 해당 연도 공휴일 중 아직 없는 날만 저장한다. */
    @PostMapping("/holidays/import")
    @PreAuthorize("@perm.has(authentication, 'saveHolidays')")
    public Map<String, Integer> importPublic(@AuthenticationPrincipal TokenUser user, @RequestParam int year) {
        UUID tenant = user.requireTenantId();
        Map<String, List<String>> days;
        try {
            days = publicHolidays.get().uri("/{year}.json", year).retrieve().body(new ParameterizedTypeReference<>() {});
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, year + "년 공휴일 정보를 가져오지 못했습니다.");
        }
        int added = 0;
        for (var d : days.entrySet()) {
            LocalDate date = LocalDate.parse(d.getKey());
            if (holidays.existsByTenantIdAndHolidayDate(tenant, date)) continue;
            String name = String.join(", ", d.getValue());
            holidays.save(new CompanyHoliday(date, tenant, name, name.startsWith("대체") ? HolidayType.SUBSTITUTE : HolidayType.PUBLIC));
            added++;
        }
        return Map.of("added", added);
    }

    public record HolidayRequest(LocalDate date, String name, HolidayType type){}
}



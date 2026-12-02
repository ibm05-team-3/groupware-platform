package com.goodlifecoder.groupware.holiday;


import com.goodlifecoder.groupware.security.entity.TokenUser;
import lombok.RequiredArgsConstructor;
import org.springframework.cglib.core.Local;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/attendance")
public class HolidayController {

    private final holidayRepository holidays;

    @PostMapping("/holidays")
    @ResponseStatus(HttpStatus.CREATED)
    public CompanyHoliday create (@AuthenticationPrincipal TokenUser user, @RequestBody HolidayRequest req){
        UUID tenant= user.requireTenantId();
        if (holidays.exsistTenantIdAndHolidayDate(tenant,req.date()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 등록된 휴일입니다.");
        return holidays.save(new CompanyHoliday(req.date(),tenant,req.name(),req.type()));
    }

    @PostMapping("/holidays")
    public List<CompanyHoliday> list(@AuthenticationPrincipal TokenUser user, @RequestParam int year ){

        return holidays.findByTenantIdAndHolidayDateBetweenOrderByHolidayDate(
                user.requireTenantId(),LocalDate.of(year,1,1), LocalDate.of(year,12,31));
    }


    public record HolidayRequest(LocalDate date, String name, HolidayType type){}
}



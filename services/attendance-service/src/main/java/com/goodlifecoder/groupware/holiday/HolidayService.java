package com.goodlifecoder.groupware.holiday;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class HolidayService {

    private final holidayRepository holidays;


}

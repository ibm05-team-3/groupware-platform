package com.goodlifecoder.groupware.leave;

import org.springframework.stereotype.Controller;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;


public class LeaveCalculator {

    public static int granted(LocalDate hire, LocalDate on){
        long y = ChronoUnit.YEARS.between(hire, on);
        if(y< 1 ) return (int)Math.min(11, ChronoUnit.MONTHS.between(hire, on));
        return (int) Math.min (25, 15 + (y - 1 ) / 2);
    }
}

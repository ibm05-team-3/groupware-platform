package com.goodlifecoder.groupware.dashboard;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;



    /*관리자 대시보드 오늘 근태 현황, 숫자는 모두 서버가 계산한다.*/
    public record DashboardToday(LocalDate date, OffsetDateTime asOf, int headcount, int targetCount,
                                 int presentCount, int lateCount, int notInCount, int onLeaveCount,
                                 List<Dept> departments, List<Day> daily){
        public record Dept(String name, int total, int present, int onLeave, int notIn){}
        public record Day(LocalDate date, int present, int target, boolean holiday){}

    }


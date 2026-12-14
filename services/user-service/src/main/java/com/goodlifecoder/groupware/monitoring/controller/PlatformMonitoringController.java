package com.goodlifecoder.groupware.monitoring.controller;

import com.goodlifecoder.groupware.monitoring.dto.MonitoringChartsResponse;
import com.goodlifecoder.groupware.monitoring.dto.MonitoringSummaryResponse;
import com.goodlifecoder.groupware.monitoring.service.MonitoringService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 본사 모니터링 화면 API. /platform/** 이므로 본사 세션만 통과한다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
@RestController
public class PlatformMonitoringController {

    private final MonitoringService monitoringService;

    public PlatformMonitoringController(MonitoringService monitoringService) {
        this.monitoringService = monitoringService;
    }

    /** 서비스 상태와 최근 5분 카드. */
    @GetMapping("/platform/monitoring/summary")
    public MonitoringSummaryResponse summary() {
        return monitoringService.summary();
    }

    /** 최근 1시간 차트. */
    @GetMapping("/platform/monitoring/charts")
    public MonitoringChartsResponse charts() {
        return monitoringService.charts();
    }
}

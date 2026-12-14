package com.goodlifecoder.groupware.monitoring.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.monitoring.dto.MonitoringChartsResponse;
import com.goodlifecoder.groupware.monitoring.dto.MonitoringSummaryResponse;
import com.goodlifecoder.groupware.monitoring.service.MonitoringService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlatformMonitoringControllerTest {

    private final MonitoringService monitoringService = org.mockito.Mockito.mock(MonitoringService.class);
    private final PlatformMonitoringController controller = new PlatformMonitoringController(monitoringService);

    @Test
    void returnsSummaryAndCharts() {
        MonitoringSummaryResponse summary = new MonitoringSummaryResponse(
                false, Instant.parse("2026-12-07T03:00:00Z"), null, List.of());
        MonitoringChartsResponse charts = new MonitoringChartsResponse(
                new MonitoringChartsResponse.Panel(List.of()),
                new MonitoringChartsResponse.Panel(List.of()),
                new MonitoringChartsResponse.Panel(List.of()),
                new MonitoringChartsResponse.Panel(List.of()));
        when(monitoringService.summary()).thenReturn(summary);
        when(monitoringService.charts()).thenReturn(charts);

        assertThat(controller.summary()).isSameAs(summary);
        assertThat(controller.charts()).isSameAs(charts);
    }
}

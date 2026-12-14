package com.goodlifecoder.groupware.monitoring.dto;

import java.util.List;

/**
 * 최근 1시간 차트 네 개. t 는 유닉스 초다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
public record MonitoringChartsResponse(
        Panel requests,
        Panel p95,
        Panel heap,
        Panel cpu
) {
    /** 서비스별 선. */
    public record Panel(List<Series> series) {
    }

    /** 한 서비스의 점. */
    public record Series(String name, List<Point> points) {
    }

    /** 시각과 값. */
    public record Point(long t, double v) {
    }
}

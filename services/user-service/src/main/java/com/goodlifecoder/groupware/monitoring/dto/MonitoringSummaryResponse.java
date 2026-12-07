package com.goodlifecoder.groupware.monitoring.dto;

import java.time.Instant;
import java.util.List;

/**
 * 모니터링 요약. Prometheus 에 연결하지 못하면 cards 는 null 이다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
public record MonitoringSummaryResponse(
        boolean prometheusAvailable,
        Instant checkedAt,
        Cards cards,
        List<ServiceStatus> services
) {
    /** 카드 네 장. 값이 없으면 그 칸만 null 이다. */
    public record Cards(
            int upCount,
            int totalCount,
            Double avgResponseMs,
            Double requestsPerMinute,
            Double errorRatePercent
    ) {
    }

    /** 스크랩 대상 한 줄. up 이 아니면 화면은 중지로 보여 준다. */
    public record ServiceStatus(String name, String instance, boolean up) {
    }
}

package com.goodlifecoder.groupware.monitoring.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.goodlifecoder.groupware.monitoring.client.PrometheusClient;
import com.goodlifecoder.groupware.monitoring.client.PrometheusQueryResult;
import com.goodlifecoder.groupware.monitoring.config.MonitoringProperties;
import com.goodlifecoder.groupware.monitoring.dto.MonitoringChartsResponse;
import com.goodlifecoder.groupware.monitoring.dto.MonitoringChartsResponse.Panel;
import com.goodlifecoder.groupware.monitoring.dto.MonitoringChartsResponse.Point;
import com.goodlifecoder.groupware.monitoring.dto.MonitoringChartsResponse.Series;
import com.goodlifecoder.groupware.monitoring.dto.MonitoringSummaryResponse;
import com.goodlifecoder.groupware.monitoring.dto.MonitoringSummaryResponse.Cards;
import com.goodlifecoder.groupware.monitoring.dto.MonitoringSummaryResponse.ServiceStatus;
import com.goodlifecoder.groupware.monitoring.query.MonitoringQueries;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Prometheus 스크랩 결과를 모니터링 화면 응답으로 바꾼다.
 * 연결에 실패하면 예외를 올리지 않고 prometheusAvailable 을 false 로 둔다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
@Service
public class MonitoringService {

    private static final long RANGE_SECONDS = 3600;
    private static final long STEP_SECONDS = 60;

    private final PrometheusClient prometheusClient;
    private final MonitoringProperties properties;
    private final Clock clock;

    /** 운영 시계. */
    @Autowired
    public MonitoringService(PrometheusClient prometheusClient, MonitoringProperties properties) {
        this(prometheusClient, properties, Clock.systemUTC());
    }

    /** 테스트가 시각을 고정할 때 쓴다. */
    MonitoringService(PrometheusClient prometheusClient, MonitoringProperties properties, Clock clock) {
        this.prometheusClient = prometheusClient;
        this.properties = properties;
        this.clock = clock;
    }

    /** 서비스 상태와 최근 5분 카드. up 쿼리가 실패하면 카드는 비운다. */
    public MonitoringSummaryResponse summary() {
        Instant checkedAt = clock.instant();
        String job = properties.job();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<PrometheusQueryResult> up = instant(executor, MonitoringQueries.up(job));
            CompletableFuture<PrometheusQueryResult> avg = instant(executor, MonitoringQueries.avgResponseMs(job));
            CompletableFuture<PrometheusQueryResult> rpm = instant(executor, MonitoringQueries.requestsPerMinute(job));
            CompletableFuture<PrometheusQueryResult> errors = instant(executor, MonitoringQueries.errorRatePercent(job));
            CompletableFuture.allOf(up, avg, rpm, errors).join();
            if (!up.join().available()) {
                return unavailable(checkedAt);
            }
            List<ServiceStatus> services = services(up.join().series());
            int upCount = (int) services.stream().filter(ServiceStatus::up).count();
            Cards cards = new Cards(
                    upCount,
                    services.size(),
                    round(scalar(avg.join()), 2),
                    round(scalar(rpm.join()), 2),
                    round(scalar(errors.join()), 2));
            return new MonitoringSummaryResponse(true, checkedAt, cards, services);
        }
    }

    /** 최근 1시간 차트. 쿼리가 실패하면 그 패널만 빈다. */
    public MonitoringChartsResponse charts() {
        long end = clock.instant().getEpochSecond();
        long start = end - RANGE_SECONDS;
        String job = properties.job();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<PrometheusQueryResult> requests =
                    range(executor, MonitoringQueries.requestRate(job), start, end);
            CompletableFuture<PrometheusQueryResult> p95 =
                    range(executor, MonitoringQueries.p95Ms(job), start, end);
            CompletableFuture<PrometheusQueryResult> heap =
                    range(executor, MonitoringQueries.heapMb(job), start, end);
            CompletableFuture<PrometheusQueryResult> cpu =
                    range(executor, MonitoringQueries.cpuPercent(job), start, end);
            CompletableFuture.allOf(requests, p95, heap, cpu).join();
            return new MonitoringChartsResponse(
                    panel(requests.join()),
                    panel(p95.join()),
                    panel(heap.join()),
                    panel(cpu.join()));
        }
    }

    /** 연결 실패는 빈 결과로 삼는다. 화면 갱신이 400 으로 끊기지 않게 한다. */
    private CompletableFuture<PrometheusQueryResult> instant(ExecutorService executor, String promql) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return prometheusClient.instant(promql);
            } catch (RuntimeException ex) {
                return PrometheusQueryResult.unavailable();
            }
        }, executor);
    }

    /** 같은 구간의 범위 쿼리. */
    private CompletableFuture<PrometheusQueryResult> range(
            ExecutorService executor, String promql, long start, long end) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return prometheusClient.range(promql, start, end, STEP_SECONDS);
            } catch (RuntimeException ex) {
                return PrometheusQueryResult.unavailable();
            }
        }, executor);
    }

    /** Prometheus 에 연결하지 못한 요약. */
    private static MonitoringSummaryResponse unavailable(Instant checkedAt) {
        return new MonitoringSummaryResponse(false, checkedAt, null, List.of());
    }

    /** up 샘플을 서비스 행으로 바꾼다. */
    private static List<ServiceStatus> services(JsonNode series) {
        List<ServiceStatus> rows = new ArrayList<>();
        if (series == null || !series.isArray()) {
            return rows;
        }
        for (JsonNode sample : series) {
            JsonNode metric = sample.path("metric");
            String instance = text(metric, "instance");
            String name = text(metric, "service");
            if (name.isBlank()) {
                name = text(metric, "job");
            }
            if (name.isBlank()) {
                name = instance;
            }
            Double value = number(sample.path("value"));
            rows.add(new ServiceStatus(name, instance, value != null && value >= 1d));
        }
        rows.sort(Comparator.comparing(ServiceStatus::name).thenComparing(ServiceStatus::instance));
        return rows;
    }

    /** 스칼라 벡터의 첫 값. 없거나 무한이면 null. */
    private static Double scalar(PrometheusQueryResult result) {
        if (result == null || !result.available() || result.series().isEmpty()) {
            return null;
        }
        return number(result.series().get(0).path("value"));
    }

    /** 구간 결과를 서비스별 점으로 모은다. NaN 은 버린다. */
    private static Panel panel(PrometheusQueryResult result) {
        if (result == null || !result.available()) {
            return new Panel(List.of());
        }
        List<Series> series = new ArrayList<>();
        for (JsonNode sample : result.series()) {
            JsonNode metric = sample.path("metric");
            String name = text(metric, "service");
            if (name.isBlank()) {
                name = text(metric, "instance");
            }
            List<Point> points = new ArrayList<>();
            for (JsonNode pair : sample.path("values")) {
                Double value = number(pair);
                if (value == null || !pair.isArray() || pair.size() < 2) {
                    continue;
                }
                long t = pair.get(0).asLong();
                Double rounded = round(value, 3);
                if (rounded != null) {
                    points.add(new Point(t, rounded));
                }
            }
            if (!name.isBlank() && !points.isEmpty()) {
                series.add(new Series(name, points));
            }
        }
        series.sort(Comparator.comparing(Series::name));
        return new Panel(series);
    }

    /** Prometheus 값은 [시각, "숫자"] 다. NaN 과 무한은 버린다. */
    private static Double number(JsonNode pair) {
        if (pair == null || !pair.isArray() || pair.size() < 2) {
            return null;
        }
        try {
            double value = Double.parseDouble(pair.get(1).asText());
            if (!Double.isFinite(value)) {
                return null;
            }
            return value;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** 라벨 문자열. 없으면 빈 문자열. */
    private static String text(JsonNode metric, String field) {
        JsonNode value = metric.get(field);
        return value == null || value.isNull() ? "" : value.asText();
    }

    /** 화면 숫자의 자릿수. null 은 그대로 둔다. */
    private static Double round(Double value, int places) {
        if (value == null) {
            return null;
        }
        double factor = Math.pow(10, places);
        return Math.round(value * factor) / factor;
    }
}

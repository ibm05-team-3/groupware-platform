package com.goodlifecoder.groupware.monitoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.goodlifecoder.groupware.monitoring.client.PrometheusClient;
import com.goodlifecoder.groupware.monitoring.client.PrometheusQueryResult;
import com.goodlifecoder.groupware.monitoring.config.MonitoringProperties;
import com.goodlifecoder.groupware.monitoring.dto.MonitoringChartsResponse;
import com.goodlifecoder.groupware.monitoring.dto.MonitoringSummaryResponse;
import com.goodlifecoder.groupware.monitoring.query.MonitoringQueries;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MonitoringServiceTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");
    private static final String JOB = "spring-services";
    private static final long END = NOW.getEpochSecond();
    private static final long START = END - 3600;

    @Test
    void summaryCountsTargetsAndRoundsCardValues() {
        ScriptedPrometheus prometheus = new ScriptedPrometheus();
        prometheus.instant(MonitoringQueries.up(JOB), """
                [
                  {"metric":{"service":"user-service","instance":"host:8082"},"value":[%d,"1"]},
                  {"metric":{"service":"api-gateway","instance":"host:18081"},"value":[%d,"0"]}
                ]
                """.formatted(END, END));
        prometheus.instant(MonitoringQueries.avgResponseMs(JOB), scalar("12.345"));
        prometheus.instant(MonitoringQueries.requestsPerMinute(JOB), scalar("3.2"));
        prometheus.instant(MonitoringQueries.errorRatePercent(JOB), scalar("NaN"));

        MonitoringSummaryResponse summary = service(prometheus).summary();

        assertThat(summary.prometheusAvailable()).isTrue();
        assertThat(summary.checkedAt()).isEqualTo(NOW);
        assertThat(summary.cards().upCount()).isEqualTo(1);
        assertThat(summary.cards().totalCount()).isEqualTo(2);
        assertThat(summary.cards().avgResponseMs()).isEqualTo(12.35);
        assertThat(summary.cards().requestsPerMinute()).isEqualTo(3.2);
        assertThat(summary.cards().errorRatePercent()).isNull();
        assertThat(summary.services()).extracting(row -> row.name() + ":" + row.up())
                .containsExactly("api-gateway:false", "user-service:true");
    }

    @Test
    void summaryWithoutPrometheusOmitsCards() {
        MonitoringSummaryResponse summary = service(new ScriptedPrometheus()).summary();

        assertThat(summary.prometheusAvailable()).isFalse();
        assertThat(summary.checkedAt()).isEqualTo(NOW);
        assertThat(summary.cards()).isNull();
        assertThat(summary.services()).isEmpty();
    }

    @Test
    void chartsKeepFinitePointsPerService() {
        ScriptedPrometheus prometheus = new ScriptedPrometheus();
        prometheus.range(MonitoringQueries.requestRate(JOB), START, END, """
                [
                  {"metric":{"service":"user-service"},"values":[[%d,"0.004"],[%d,"NaN"]]},
                  {"metric":{"service":"api-gateway"},"values":[[%d,"1.2"]]}
                ]
                """.formatted(START, END, END));
        prometheus.range(MonitoringQueries.p95Ms(JOB), START, END, "[]");
        prometheus.range(MonitoringQueries.heapMb(JOB), START, END, """
                [{"metric":{"service":"user-service"},"values":[[%d,"128.126"]]}]
                """.formatted(END));
        prometheus.range(MonitoringQueries.cpuPercent(JOB), START, END, "[]");

        MonitoringChartsResponse charts = service(prometheus).charts();

        assertThat(charts.requests().series()).extracting(series -> series.name())
                .containsExactly("api-gateway", "user-service");
        assertThat(charts.requests().series().get(1).points()).containsExactly(
                new MonitoringChartsResponse.Point(START, 0.004));
        assertThat(charts.p95().series()).isEmpty();
        assertThat(charts.heap().series().get(0).points()).containsExactly(
                new MonitoringChartsResponse.Point(END, 128.126));
        assertThat(charts.cpu().series()).isEmpty();
    }

    @Test
    void chartsAreEmptyWhenPrometheusIsDown() {
        MonitoringChartsResponse charts = service(new ScriptedPrometheus()).charts();

        assertThat(charts.requests().series()).isEmpty();
        assertThat(charts.p95().series()).isEmpty();
        assertThat(charts.heap().series()).isEmpty();
        assertThat(charts.cpu().series()).isEmpty();
    }

    private static MonitoringService service(PrometheusClient prometheus) {
        return new MonitoringService(
                prometheus,
                new MonitoringProperties("http://localhost:9090", JOB),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static String scalar(String value) {
        return "[{\"metric\":{},\"value\":[" + END + ",\"" + value + "\"]}]";
    }

    /** 쿼리 문자열로 결과를 고른다. 없는 쿼리는 연결 불가다. */
    private static final class ScriptedPrometheus implements PrometheusClient {
        private final Map<String, PrometheusQueryResult> instants = new HashMap<>();
        private final Map<String, PrometheusQueryResult> ranges = new HashMap<>();

        void instant(String query, String series) {
            instants.put(query, PrometheusQueryResult.ok(parse(series)));
        }

        void range(String query, long start, long end, String series) {
            ranges.put(query + "|" + start + "|" + end, PrometheusQueryResult.ok(parse(series)));
        }

        @Override
        public PrometheusQueryResult instant(String query) {
            return instants.getOrDefault(query, PrometheusQueryResult.unavailable());
        }

        @Override
        public PrometheusQueryResult range(String query, long startEpochSeconds, long endEpochSeconds, long stepSeconds) {
            assertThat(stepSeconds).isEqualTo(60);
            return ranges.getOrDefault(
                    query + "|" + startEpochSeconds + "|" + endEpochSeconds,
                    PrometheusQueryResult.unavailable());
        }

        private static JsonNode parse(String series) {
            try {
                return JSON.readTree(series);
            } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
                throw new IllegalArgumentException(ex);
            }
        }
    }
}

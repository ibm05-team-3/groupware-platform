package com.goodlifecoder.groupware.monitoring.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

/**
 * Prometheus HTTP API 한 번의 결과. series 는 data.result 배열이다.
 * available 이 아니면 Prometheus 에 연결하지 못한 것이다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
public record PrometheusQueryResult(boolean available, JsonNode series) {

    private static final JsonNode EMPTY = JsonNodeFactory.instance.arrayNode();

    /** 연결 실패나 본문을 읽지 못한 경우. */
    public static PrometheusQueryResult unavailable() {
        return new PrometheusQueryResult(false, EMPTY);
    }

    /** HTTP 는 성공했다. PromQL 오류면 series 는 빈 배열이다. */
    public static PrometheusQueryResult ok(JsonNode series) {
        return new PrometheusQueryResult(true, series == null || !series.isArray() ? EMPTY : series);
    }
}

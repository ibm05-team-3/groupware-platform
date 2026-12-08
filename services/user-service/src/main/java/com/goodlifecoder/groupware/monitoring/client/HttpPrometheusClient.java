package com.goodlifecoder.groupware.monitoring.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Prometheus /api/v1/query 와 /api/v1/query_range 를 호출한다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
@Component
public class HttpPrometheusClient implements PrometheusClient {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient prometheusRestClient;

    public HttpPrometheusClient(@Qualifier("prometheusRestClient") RestClient prometheusRestClient) {
        this.prometheusRestClient = prometheusRestClient;
    }

    /** 즉시 쿼리. PromQL의 중괄호를 주소 템플릿으로 읽지 않게 변수로 넘긴다. */
    @Override
    public PrometheusQueryResult instant(String query) {
        return get("/api/v1/query?query={query}", query);
    }

    /** 구간 쿼리. PromQL의 중괄호를 주소 템플릿으로 읽지 않게 변수로 넘긴다. */
    @Override
    public PrometheusQueryResult range(String query, long startEpochSeconds, long endEpochSeconds, long stepSeconds) {
        return get(
                "/api/v1/query_range?query={query}&start={start}&end={end}&step={step}",
                query,
                startEpochSeconds,
                endEpochSeconds,
                stepSeconds);
    }

    /** 전송 실패와 깨진 본문은 연결 불가다. status 가 success 가 아니면 빈 시계열이다. */
    static PrometheusQueryResult parse(String body) {
        if (body == null || body.isBlank()) {
            return PrometheusQueryResult.unavailable();
        }
        try {
            JsonNode root = JSON.readTree(body);
            if (!"success".equals(root.path("status").asText())) {
                return PrometheusQueryResult.ok(null);
            }
            return PrometheusQueryResult.ok(root.path("data").path("result"));
        } catch (JsonProcessingException ex) {
            return PrometheusQueryResult.unavailable();
        }
    }

    /** 4xx, 5xx, 시간 초과는 연결 불가다. */
    private PrometheusQueryResult get(String uri, Object... variables) {
        try {
            String body = prometheusRestClient.get().uri(uri, variables).retrieve().body(String.class);
            return parse(body);
        } catch (RestClientException ex) {
            return PrometheusQueryResult.unavailable();
        }
    }
}

package com.goodlifecoder.groupware.monitoring.client;

/**
 * Prometheus HTTP API. 구현은 실패를 예외로 올리지 않고 결과로 돌려준다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
public interface PrometheusClient {

    /** 현재 시각의 벡터 쿼리. */
    PrometheusQueryResult instant(String query);

    /** start, end, step 은 초 단위다. */
    PrometheusQueryResult range(String query, long startEpochSeconds, long endEpochSeconds, long stepSeconds);
}

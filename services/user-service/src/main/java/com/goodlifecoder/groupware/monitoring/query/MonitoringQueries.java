package com.goodlifecoder.groupware.monitoring.query;

/**
 * 모니터링 화면이 쓰는 PromQL. job 은 compose 와 k8s 의 spring-services 다.
 * 액추에이터 스크랩은 요청 수와 오류율에서 뺀다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
public final class MonitoringQueries {

    private MonitoringQueries() {
    }

    /** 스크랩 성공 여부. 1 이면 그 인스턴스가 떠 있다. */
    public static String up(String job) {
        return "up{job=\"" + escape(job) + "\"}";
    }

    /** 최근 5분 평균 응답 시간(밀리초). */
    public static String avgResponseMs(String job) {
        String filter = http(job);
        return "1000 * sum(rate(http_server_requests_seconds_sum{" + filter + "}[5m]))"
                + " / sum(rate(http_server_requests_seconds_count{" + filter + "}[5m]))";
    }

    /** 최근 5분 분당 요청. */
    public static String requestsPerMinute(String job) {
        return "sum(rate(http_server_requests_seconds_count{" + http(job) + "}[5m])) * 60";
    }

    /** 최근 5분 5xx 비율(퍼센트). */
    public static String errorRatePercent(String job) {
        String filter = http(job);
        return "100 * sum(rate(http_server_requests_seconds_count{" + filter + ",status=~\"5..\"}[5m]))"
                + " / sum(rate(http_server_requests_seconds_count{" + filter + "}[5m]))";
    }

    /** 최근 1시간 초당 요청. */
    public static String requestRate(String job) {
        return "sum by (service) (rate(http_server_requests_seconds_count{" + http(job) + "}[1m]))";
    }

    /** 최근 1시간 응답 시간 p95(밀리초). 히스토그램 버킷이 있어야 값이 나온다. */
    public static String p95Ms(String job) {
        return "histogram_quantile(0.95, sum by (service, le) (rate(http_server_requests_seconds_bucket{"
                + http(job) + "}[5m]))) * 1000";
    }

    /** 힙 사용량(MB). */
    public static String heapMb(String job) {
        return "sum by (service) (jvm_memory_used_bytes{job=\"" + escape(job) + "\",area=\"heap\"}) / 1024 / 1024";
    }

    /** 프로세스 CPU 사용률(퍼센트). */
    public static String cpuPercent(String job) {
        return "avg by (service) (process_cpu_usage{job=\"" + escape(job) + "\"}) * 100";
    }

    /** 업무 요청만. 액추에이터 경로는 수집 트래픽이라 뺀다. */
    private static String http(String job) {
        return "job=\"" + escape(job) + "\",uri!~\"/actuator.*\"";
    }

    /** job 라벨에 따옴표가 들어와도 PromQL 문자열이 깨지지 않게 한다. */
    private static String escape(String job) {
        return job.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}

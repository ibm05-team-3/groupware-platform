package com.goodlifecoder.groupware.monitoring.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 본사 모니터링이 조회하는 Prometheus 주소와 스크랩 job 이름.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
@ConfigurationProperties(prefix = "monitoring")
public record MonitoringProperties(
        @DefaultValue("http://localhost:9090") String prometheusUrl,
        @DefaultValue("spring-services") String job
) {
    public MonitoringProperties {
        if (prometheusUrl == null || prometheusUrl.isBlank()) {
            prometheusUrl = "http://localhost:9090";
        } else if (prometheusUrl.endsWith("/")) {
            prometheusUrl = prometheusUrl.substring(0, prometheusUrl.length() - 1);
        }
        if (job == null || job.isBlank()) {
            job = "spring-services";
        }
    }
}

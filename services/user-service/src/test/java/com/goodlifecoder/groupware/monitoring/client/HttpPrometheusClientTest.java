package com.goodlifecoder.groupware.monitoring.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class HttpPrometheusClientTest {

    @Test
    void readsASuccessfulVector() {
        PrometheusQueryResult result = HttpPrometheusClient.parse("""
                {"status":"success","data":{"resultType":"vector","result":[{"metric":{"service":"user-service"},"value":[10,"1"]}]}}
                """);

        assertThat(result.available()).isTrue();
        assertThat(result.series()).hasSize(1);
        assertThat(result.series().get(0).path("metric").path("service").asText()).isEqualTo("user-service");
    }

    @Test
    void queryErrorIsAnEmptySeries() {
        PrometheusQueryResult result = HttpPrometheusClient.parse("""
                {"status":"error","errorType":"bad_data","error":"parse error"}
                """);

        assertThat(result.available()).isTrue();
        assertThat(result.series()).isEmpty();
    }

    @Test
    void brokenBodyIsUnavailable() {
        assertThat(HttpPrometheusClient.parse("not-json").available()).isFalse();
        assertThat(HttpPrometheusClient.parse("").available()).isFalse();
        assertThat(HttpPrometheusClient.parse(null).available()).isFalse();
    }

    @Test
    void sendsPromqlBracesAsAQueryValue() throws Exception {
        AtomicReference<String> rawQuery = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/query", exchange -> {
            rawQuery.set(exchange.getRequestURI().getRawQuery());
            byte[] body = """
                    {"status":"success","data":{"resultType":"vector","result":[]}}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            RestClient restClient = RestClient.builder()
                    .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                    .build();
            PrometheusQueryResult result = new HttpPrometheusClient(restClient)
                    .instant("up{job=\"spring-services\"}");

            assertThat(result.available()).isTrue();
            assertThat(URLDecoder.decode(rawQuery.get(), StandardCharsets.UTF_8))
                    .isEqualTo("query=up{job=\"spring-services\"}");
        } finally {
            server.stop(0);
        }
    }
}

package io.quarkus.it.observation.micrometer.opentelemetry;

import static io.restassured.RestAssured.get;
import static io.restassured.RestAssured.given;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.is;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.opentelemetry.sdk.metrics.data.HistogramPointData;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.opentelemetry.MetricExporterClient;

@QuarkusTest
public class ObservationMicrometerOtelTest {

    @TestHTTPResource
    URI applicationUri;

    MetricExporterClient metricExporter() {
        return MetricExporterClient.at(applicationUri);
    }

    @BeforeEach
    void reset() {
        given().get("/reset").then().statusCode(200);
    }

    @Test
    void manualObservationProducesSpanAndOtelMetrics() {
        given()
                .get("/observation/manual")
                .then()
                .statusCode(200)
                .body(is("manual-result"));

        List<Map<String, Object>> spans = getSpans(1);
        Map<String, Object> span = findSpanByName(spans, "manual.operation");
        assertThat(span).isNotNull();
        Map attributes = (Map) span.get("attributes");
        assertThat(attributes.get("operation.type")).isEqualTo("manual");

        await().atMost(5, SECONDS).untilAsserted(() -> {
            long count = getTimerCount("manual.operation");
            assertThat(count).isEqualTo(1);
        });
    }

    @Test
    void observedInterceptorProducesSpanAndOtelMetrics() {
        given()
                .get("/observation/observed")
                .then()
                .statusCode(200)
                .body(is("observed-result"));

        List<Map<String, Object>> spans = getSpans(1);
        Map<String, Object> span = findSpanByName(spans, "ObservedService#doWork");
        assertThat(span).isNotNull();

        await().atMost(5, SECONDS).untilAsserted(() -> {
            long count = getTimerCount("doWork");
            assertThat(count).isEqualTo(1);
        });
    }

    private long getTimerCount(String metricName) {
        List<HistogramPointData> points = getMetrics(metricName).stream()
                .flatMap(metric -> metric.getHistogramData().getPoints().stream()).toList();
        assertThat(points).isNotEmpty();
        return points.get(0).getCount();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> getSpans(int minCount) {
        await().atMost(5, SECONDS).untilAsserted(() -> {
            List<Map<String, Object>> result = get("/export").as(List.class);
            assertThat(result).hasSizeGreaterThanOrEqualTo(minCount);
        });
        return get("/export").as(List.class);
    }

    private List<MetricData> getMetrics(String metricName) {
        return metricExporter().fetch().stream().filter(metric -> metric.getName().equals(metricName)).toList();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> findSpanByName(List<Map<String, Object>> spans, String name) {
        return spans.stream()
                .filter(s -> name.equals(s.get("name")))
                .findFirst()
                .orElse(null);
    }
}

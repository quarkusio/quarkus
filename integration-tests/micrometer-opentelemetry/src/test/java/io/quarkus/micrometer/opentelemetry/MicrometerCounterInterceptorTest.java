package io.quarkus.micrometer.opentelemetry;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.restassured.RestAssured.get;
import static io.restassured.RestAssured.given;
import static java.net.HttpURLConnection.HTTP_OK;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.opentelemetry.MetricExporterClient;
import io.restassured.common.mapper.TypeRef;

@QuarkusTest
public class MicrometerCounterInterceptorTest {

    @TestHTTPResource
    URI applicationUri;

    MetricExporterClient metricExporter() {
        return MetricExporterClient.at(applicationUri);
    }

    @BeforeEach
    @AfterEach
    void reset() {
        given().get("/reset").then().statusCode(HTTP_OK);
    }

    @Test
    void testCountAllMetrics_MetricsOnSuccess() {
        given()
                .when()
                .get("/count")
                .then()
                .statusCode(200);

        metricExporter().awaitMetric("metric.all", Duration.ofSeconds(5), metric -> assertThat(metric)
                .hasDoubleSumSatisfying(sum -> sum.hasPointsSatisfying(point -> point.hasValue(1d))));
    }

    private List<Map<String, Object>> getSpans() {
        return get("/export").body().as(new TypeRef<>() {
        });
    }
}

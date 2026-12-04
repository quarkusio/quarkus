package io.quarkus.it.opentelemetry;

import static io.opentelemetry.sdk.metrics.data.MetricDataType.*;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.restassured.RestAssured.get;
import static io.restassured.RestAssured.given;
import static java.net.HttpURLConnection.HTTP_OK;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.opentelemetry.sdk.metrics.data.DoublePointData;
import io.opentelemetry.sdk.metrics.data.HistogramPointData;
import io.opentelemetry.sdk.metrics.data.LongPointData;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.metrics.data.MetricDataType;
import io.opentelemetry.sdk.metrics.data.PointData;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.common.JdkUtil;
import io.quarkus.test.opentelemetry.MetricExporterClient;
import io.restassured.common.mapper.TypeRef;

@QuarkusTest
public class MetricsTest {
    @TestHTTPResource
    URI applicationUri;

    MetricExporterClient metricExporter() {
        return MetricExporterClient.at(applicationUri);
    }

    @BeforeEach
    @AfterEach
    void reset() {
        await().atMost(5, SECONDS).until(() -> {
            // make sure spans are cleared
            List<Map<String, Object>> spans = getSpans();
            if (!spans.isEmpty()) {
                given().get("/reset").then().statusCode(HTTP_OK);
            }
            return spans.isEmpty();
        });
    }

    private List<Map<String, Object>> getSpans() {
        return get("/export").body().as(new TypeRef<>() {
        });
    }

    @Test
    public void directCounterTest() {
        given()
                .when()
                .get("/direct-metrics")
                .then()
                .statusCode(200);
        given()
                .when().get("/direct-metrics")
                .then()
                .statusCode(200);

        await().atMost(10, SECONDS).until(() -> getSpans().size() >= 2);
        assertEquals(2, getSpans().size(), () -> "The spans are " + getSpans());
        metricExporter().awaitMetric("direct-trace-counter", Duration.ofSeconds(10), metric -> assertThat(metric)
                .hasLongSumSatisfying(sum -> sum.hasPointsSatisfying(point -> point.hasValue(2))));
    }

    @Test
    void testAllJvmMetrics() {
        // Force GC to run in order to generate metrics data
        System.gc();

        // generate load
        given()
                .when()
                .get("/nopath")
                .then()
                .statusCode(200);

        Set<MetricToAssert> allMetrics = getJvmMetricsToAssert();

        await().atMost(10, SECONDS).untilAsserted(() -> {
            assertThat(metricExporter().fetch()).extracting(MetricData::getName)
                    .containsAll(allMetrics.stream().map(MetricToAssert::name).toList());
        });

        Set<String> flakyMetrics = new HashSet<>();
        flakyMetrics.add("jvm.memory.used_after_last_gc");
        flakyMetrics.add("jvm.cpu.limit");
        flakyMetrics.add("jvm.cpu.recent_utilization");
        flakyMetrics.add("jvm.system.cpu.utilization");
        if (JdkUtil.isSemeru()) {
            // this one has been flaky on CI with Semeru
            flakyMetrics.add("jvm.memory.used");
        }

        allMetrics.forEach(metricToAssert -> {

            // metric is there and has at least 1 reading
            metricExporter().awaitMetric(metricToAssert.name(), Duration.ofSeconds(10), metric -> {
                // skip assertions from flaky metrics
                if (!flakyMetrics.contains(metricToAssert.name())) {
                    // Correct values might take some time to register
                    assertThat(getLastReading(metric))
                            .withFailMessage("Metric must be greater than 0: " + metricToAssert.name)
                            .isGreaterThan(0d);
                }
            });
        });
    }

    @Test
    void testServerRequestDuration() {
        given()
                .when()
                .get("/nopath")
                .then()
                .statusCode(200);

        // at least one endpoint was called once
        metricExporter().awaitMetric("http.server.request.duration", Duration.ofSeconds(10),
                metric -> assertThat(metric.getHistogramData().getPoints()).first()
                        .satisfies(point -> assertThat(point.getCount()).isGreaterThanOrEqualTo(1)));
    }

    record MetricToAssert(String name, String description, String metricUnit, MetricDataType metricType) {
    }

    protected Set<MetricToAssert> getJvmMetricsToAssert() {
        Set<MetricToAssert> jvmMetrics = new HashSet<>();

        // metrics.add(new MetricToAssert("http.server.request.duration", "Duration of HTTP server requests.", "s", HISTOGRAM)); // just because we generate load with HTTP
        jvmMetrics.add(new MetricToAssert("jvm.memory.committed", "Measure of memory committed.", "By", LONG_SUM));
        jvmMetrics.add(new MetricToAssert("jvm.memory.used", "Measure of memory used.", "By", LONG_SUM));
        // Not on native
        jvmMetrics.add(new MetricToAssert("jvm.memory.limit", "Measure of max obtainable memory.", "By", LONG_SUM));
        jvmMetrics.add(new MetricToAssert("jvm.memory.used_after_last_gc",
                "Measure of memory used, as measured after the most recent garbage collection event on this pool.",
                "By", LONG_SUM));
        // not on native
        jvmMetrics.add(new MetricToAssert("jvm.gc.duration", "Duration of JVM garbage collection actions.", "s", HISTOGRAM));
        jvmMetrics.add(new MetricToAssert("jvm.class.count", "Number of classes currently loaded.", "{class}", LONG_SUM));
        jvmMetrics
                .add(new MetricToAssert("jvm.class.loaded", "Number of classes loaded since JVM start.", "{class}", LONG_SUM));
        jvmMetrics.add(
                new MetricToAssert("jvm.class.unloaded", "Number of classes unloaded since JVM start.", "{class}", LONG_SUM));
        jvmMetrics.add(new MetricToAssert("jvm.cpu.count", "Number of processors available to the Java virtual machine.",
                "{cpu}", LONG_SUM));
        // jvm.system.cpu.utilization instead, on native
        jvmMetrics.add(
                new MetricToAssert("jvm.cpu.time", "CPU time used by the process as reported by the JVM.", "s", DOUBLE_SUM));
        jvmMetrics.add(new MetricToAssert("jvm.cpu.recent_utilization",
                "Recent CPU utilization for the process as reported by the JVM.", "1", DOUBLE_GAUGE));
        jvmMetrics.add(new MetricToAssert("jvm.thread.count", "Number of executing platform threads.", "{thread}", LONG_SUM));

        // not supported on Semeru
        if (!JdkUtil.isSemeru()) {
            jvmMetrics.add(new MetricToAssert("jvm.cpu.limit", "", "1", LONG_SUM));
            jvmMetrics.add(new MetricToAssert("jvm.cpu.longlock", "Long lock times", "s", HISTOGRAM));
            jvmMetrics.add(new MetricToAssert("jvm.cpu.context_switch", "", "Hz", DOUBLE_SUM));

            // not on native
            jvmMetrics.add(new MetricToAssert("jvm.network.io", "Network read/write bytes.", "By", HISTOGRAM));
            jvmMetrics.add(new MetricToAssert("jvm.network.time", "Network read/write duration.", "s", HISTOGRAM));
        }

        return jvmMetrics;
    }

    private static double getLastReading(MetricData metric) {
        // get last data point
        PointData last = null;
        for (PointData point : metric.getData().getPoints()) {
            last = point;
        }
        if (last instanceof HistogramPointData histogramPoint) {
            return histogramPoint.getSum();
        }
        if (last instanceof LongPointData longPoint) {
            return longPoint.getValue();
        }
        return ((DoublePointData) last).getValue();
    }
}

package io.quarkus.opentelemetry.deployment.metrics;

import static io.opentelemetry.sdk.metrics.data.MetricDataType.*;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

import org.awaitility.Awaitility;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.opentelemetry.sdk.autoconfigure.spi.metrics.ConfigurableMetricExporterProvider;
import io.opentelemetry.sdk.autoconfigure.spi.traces.ConfigurableSpanExporterProvider;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.quarkus.opentelemetry.deployment.common.exporter.InMemoryMetricExporter;
import io.quarkus.opentelemetry.deployment.common.exporter.InMemoryMetricExporterProvider;
import io.quarkus.opentelemetry.deployment.common.exporter.TestSpanExporter;
import io.quarkus.opentelemetry.deployment.common.exporter.TestSpanExporterProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

/**
 * Validate all JVM metrics being produced.
 */
public class JvmMetricsTest extends BaseJvmMetricsTest {
    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .setArchiveProducer(
                    () -> ShrinkWrap.create(JavaArchive.class)
                            .addClasses(InMemoryMetricExporter.class, InMemoryMetricExporterProvider.class,
                                    TestSpanExporter.class, TestSpanExporterProvider.class)
                            .addAsServiceProvider(ConfigurableMetricExporterProvider.class,
                                    InMemoryMetricExporterProvider.class)
                            .addAsServiceProvider(ConfigurableSpanExporterProvider.class, TestSpanExporterProvider.class))
            // A span exporter is required: since OTel SDK 1.67.0 a tracer provider with no span
            // processor hands out no-op tracers, so otel.sdk.span.* would never be recorded.
            .overrideConfigKey("quarkus.otel.traces.exporter", "test-span-exporter")
            .overrideConfigKey("quarkus.otel.logs.exporter", "none")
            .overrideConfigKey("quarkus.otel.metrics.exporter", "in-memory")
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideRuntimeConfigKey("quarkus.otel.metric.export.interval", "300ms")
            .overrideRuntimeConfigKey("quarkus.otel.bsp.schedule.delay", "50ms")
            .addBuildChainCustomizer(assertJfrNativeImageOutputs(false));

    @Test
    void allMetrics() throws InterruptedException {
        Set<MetricToAssert> allMetrics = new HashSet<>();

        allMetrics.add(new MetricToAssert("http.server.request.duration", "Duration of HTTP server requests.", "s", HISTOGRAM)); // just because we generate load with HTTP
        allMetrics.add(new MetricToAssert("jvm.memory.committed", "Measure of memory committed.", "By", LONG_SUM));
        allMetrics.add(new MetricToAssert("jvm.memory.used", "Measure of memory used.", "By", LONG_SUM));
        // Not on native
        allMetrics.add(new MetricToAssert("jvm.memory.limit", "Measure of max obtainable memory.", "By", LONG_SUM));
        allMetrics.add(new MetricToAssert("jvm.memory.used_after_last_gc",
                "Measure of memory used, as measured after the most recent garbage collection event on this pool.",
                "By", LONG_SUM));
        // not on native
        allMetrics.add(new MetricToAssert("jvm.gc.duration", "Duration of JVM garbage collection actions.", "s", HISTOGRAM));
        allMetrics.add(new MetricToAssert("jvm.class.count", "Number of classes currently loaded.", "{class}", LONG_SUM));
        allMetrics
                .add(new MetricToAssert("jvm.class.loaded", "Number of classes loaded since JVM start.", "{class}", LONG_SUM));
        allMetrics.add(
                new MetricToAssert("jvm.class.unloaded", "Number of classes unloaded since JVM start.", "{class}", LONG_SUM));
        allMetrics.add(new MetricToAssert("jvm.cpu.count", "Number of processors available to the Java virtual machine.",
                "{cpu}", LONG_SUM));
        // jvm.system.cpu.utilization instead, on native
        allMetrics.add(
                new MetricToAssert("jvm.cpu.time", "CPU time used by the process as reported by the JVM.", "s", DOUBLE_SUM));
        allMetrics.add(new MetricToAssert("jvm.cpu.recent_utilization",
                "Recent CPU utilization for the process as reported by the JVM.", "1", DOUBLE_GAUGE));
        allMetrics.add(new MetricToAssert("jvm.thread.count", "Number of executing platform threads.", "{thread}", LONG_SUM));

        // SDK self-diagnostics metrics
        allMetrics.add(new MetricToAssert("otel.sdk.span.live",
                "The number of created spans with `recording=true` for which the end operation has not been called yet.",
                "{span}", LONG_SUM));
        allMetrics.add(new MetricToAssert("otel.sdk.span.started",
                "The number of created spans.",
                "{span}", LONG_SUM));
        allMetrics.add(new MetricToAssert("otel.sdk.metric_reader.collection.duration",
                "The duration of the collect operation of the metric reader.",
                "s", HISTOGRAM));
        // Emitted by the BatchSpanProcessor once a span exporter is configured
        allMetrics.add(new MetricToAssert("otel.sdk.processor.span.processed",
                "The number of spans for which the processing has finished, either successful or failed.",
                "{span}", LONG_SUM));
        allMetrics.add(new MetricToAssert("otel.sdk.processor.span.queue.capacity",
                "The maximum number of spans the queue of a given instance of an SDK span processor can hold.",
                "{span}", LONG_SUM));
        allMetrics.add(new MetricToAssert("otel.sdk.processor.span.queue.size",
                "The number of spans in the queue of a given instance of an SDK span processor.",
                "{span}", LONG_SUM));

        // Force GC to run
        System.gc();

        // only to get some load
        RestAssured.when()
                .get("/span").then()
                .statusCode(200)
                .body(is("hello"));

        Awaitility.await().atMost(10, SECONDS)
                .untilAsserted(
                        () -> assertThat(metricExporter.getFinishedMetricItems().stream()
                                .map(MetricData::getName)
                                .collect(Collectors.toSet())).containsExactlyInAnyOrderElementsOf(
                                        allMetrics.stream().map(MetricToAssert::name).toList()));

        List<MetricData> finishedMetricItems = metricExporter.getFinishedMetricItems();

        Set<String> foundMetricNames = finishedMetricItems.stream()
                .map(MetricData::getName)
                .collect(Collectors.toSet());

        assertThat(foundMetricNames).isEqualTo(allMetrics.stream()
                .map(MetricToAssert::name)
                .collect(Collectors.toSet()));

        allMetrics.forEach(metric -> {
            assertMetric(metric);
        });
    }

    @Test
    void noJfrRecordingStream() {
        // The JFR based JVM metrics are disabled by default, so no JFR recording stream is started.
        // Wait, because the stream of a test that enables them may still be stopping in this JVM.
        Awaitility.await().atMost(10, SECONDS)
                .untilAsserted(() -> assertThat(Thread.getAllStackTraces().keySet())
                        .extracting(Thread::getName)
                        .doesNotContain(JFR_METRICS_RUNNER_THREAD));
    }

    @Path("/")
    public static class SpanResource {
        @GET
        @Path("/span")
        public Response span() {
            return Response.ok("hello").build();
        }
    }
}

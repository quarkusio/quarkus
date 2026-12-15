package io.quarkus.opentelemetry.deployment.metrics;

import static io.opentelemetry.sdk.metrics.data.MetricDataType.DOUBLE_SUM;
import static io.opentelemetry.sdk.metrics.data.MetricDataType.HISTOGRAM;
import static io.opentelemetry.sdk.metrics.data.MetricDataType.LONG_SUM;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.Set;
import java.util.stream.Collectors;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

import org.awaitility.Awaitility;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIf;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.opentelemetry.sdk.autoconfigure.spi.metrics.ConfigurableMetricExporterProvider;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.quarkus.opentelemetry.deployment.common.exporter.InMemoryMetricExporter;
import io.quarkus.opentelemetry.deployment.common.exporter.InMemoryMetricExporterProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

/**
 * The JVM metrics based on JFR events are independent of the JMX based ones: only the JFR based metrics are produced
 * when the JMX based metrics are disabled.
 */
// The JFR events these metrics are based on are not supported on Semeru
@DisabledIf("io.quarkus.test.junit.common.JdkUtil#isSemeru")
public class JvmJfrMetricsOnlyTest extends BaseJvmMetricsTest {
    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .setArchiveProducer(
                    () -> ShrinkWrap.create(JavaArchive.class)
                            .addClasses(InMemoryMetricExporter.class, InMemoryMetricExporterProvider.class)
                            .addAsServiceProvider(ConfigurableMetricExporterProvider.class,
                                    InMemoryMetricExporterProvider.class))
            .overrideConfigKey("quarkus.otel.instrument.jvm-jfr-metrics", "true")
            .overrideConfigKey("quarkus.otel.traces.exporter", "none")
            .overrideConfigKey("quarkus.otel.logs.exporter", "none")
            .overrideConfigKey("quarkus.otel.metrics.exporter", "in-memory")
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideRuntimeConfigKey("quarkus.otel.instrument.jvm-metrics", "false")
            .overrideRuntimeConfigKey("quarkus.otel.instrument.http-server-metrics", "false")
            .overrideRuntimeConfigKey("quarkus.otel.metric.export.interval", "300ms");

    @Test
    void onlyJfrMetrics() {
        Set<MetricToAssert> jfrMetrics = Set.of(
                new MetricToAssert("jvm.cpu.limit", "", "1", LONG_SUM),
                new MetricToAssert("jvm.cpu.longlock", "Long lock times", "s", HISTOGRAM),
                new MetricToAssert("jvm.cpu.context_switch", "", "Hz", DOUBLE_SUM),
                new MetricToAssert("jvm.network.io", "Network read/write bytes.", "By", HISTOGRAM),
                new MetricToAssert("jvm.network.time", "Network read/write duration.", "s", HISTOGRAM));

        // only to get some load
        RestAssured.when()
                .get("/hello").then()
                .statusCode(200)
                .body(is("hello"));

        Awaitility.await().atMost(10, SECONDS)
                .untilAsserted(() -> assertThat(metricExporter.getFinishedMetricItems().stream()
                        .map(MetricData::getName)
                        .filter(name -> name.startsWith("jvm."))
                        .collect(Collectors.toSet()))
                        .containsExactlyInAnyOrderElementsOf(jfrMetrics.stream().map(MetricToAssert::name).toList()));

        jfrMetrics.forEach(this::assertMetric);
    }

    @Path("/")
    public static class HelloResource {
        @GET
        @Path("/hello")
        public Response hello() {
            return Response.ok("hello").build();
        }
    }
}

package io.quarkus.it.opentelemetry;

import static io.opentelemetry.sdk.metrics.data.MetricDataType.DOUBLE_GAUGE;
import static io.opentelemetry.sdk.metrics.data.MetricDataType.DOUBLE_SUM;
import static io.opentelemetry.sdk.metrics.data.MetricDataType.HISTOGRAM;
import static io.opentelemetry.sdk.metrics.data.MetricDataType.LONG_SUM;

import java.util.Set;

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import io.quarkus.test.junit.QuarkusIntegrationTest;

/**
 * Manual test.
 *
 * Native version of {@link JfrMetricsTest}. It needs a native executable built with
 * {@code quarkus.otel.instrument.jvm-jfr-metrics=true}, so it is not part of the regular build. Run it manually with:
 *
 * <pre>
 * ./mvnw clean install -f integration-tests/opentelemetry -Dnative -Dquarkus.otel.instrument.jvm-jfr-metrics=true \
 *         -Dnative.surefire.skip -Dit.test=JfrMetricsIT
 * </pre>
 */
@QuarkusIntegrationTest
@EnabledIfSystemProperty(named = "quarkus.otel.instrument.jvm-jfr-metrics", matches = "true")
public class JfrMetricsIT extends JfrMetricsTest {

    @Override
    protected Set<MetricToAssert> getJvmMetricsToAssert() {
        return Set.of(
                // The same as MetricsIT
                new MetricToAssert("jvm.memory.committed", "Measure of memory committed.", "By", LONG_SUM),
                new MetricToAssert("jvm.memory.used", "Measure of memory used.", "By", LONG_SUM),
                new MetricToAssert("jvm.memory.used_after_last_gc",
                        "Measure of memory used, as measured after the most recent garbage collection event on this pool.",
                        "By", LONG_SUM),
                new MetricToAssert("jvm.cpu.count",
                        "Number of processors available to the Java virtual machine.", "{cpu}", LONG_SUM),
                new MetricToAssert("jvm.cpu.time", "CPU time used by the process as reported by the JVM.", "s", DOUBLE_SUM),
                new MetricToAssert("jvm.cpu.recent_utilization",
                        "Recent CPU utilization for the process as reported by the JVM.", "1", DOUBLE_GAUGE),
                new MetricToAssert("jvm.thread.count", "Number of executing platform threads.", "{thread}",
                        LONG_SUM),
                // Based on JFR events
                new MetricToAssert("jvm.class.count", "Number of classes currently loaded.", "{class}", LONG_SUM),
                new MetricToAssert("jvm.class.loaded", "Number of classes loaded since JVM start.", "{class}", LONG_SUM),
                new MetricToAssert("jvm.cpu.limit", "", "1", LONG_SUM),
                new MetricToAssert("jvm.system.cpu.utilization",
                        "Recent CPU utilization for the whole system as reported by the JVM.", "1", DOUBLE_GAUGE),
                new MetricToAssert("jvm.cpu.longlock", "Long lock times", "s", HISTOGRAM),
                new MetricToAssert("jvm.network.io", "Network read/write bytes.", "By", HISTOGRAM),
                new MetricToAssert("jvm.network.time", "Network read/write duration.", "s", HISTOGRAM),
                new MetricToAssert("jvm.memory.allocation", "Measure of memory allocations.", "By", HISTOGRAM)

        // Always 0 on native: a native executable does not unload classes
        //                new MetricToAssert("jvm.class.unloaded", "Number of classes unloaded since JVM start.",
        //                        "{class}", LONG_SUM),
        // Always 0 on native: there is no jdk.ThreadContextSwitchRate event
        //                new MetricToAssert("jvm.cpu.context_switch", "", "Hz", DOUBLE_SUM),
        );
    }
}

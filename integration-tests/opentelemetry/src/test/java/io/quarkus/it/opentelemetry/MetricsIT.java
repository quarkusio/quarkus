package io.quarkus.it.opentelemetry;

import static io.opentelemetry.sdk.metrics.data.MetricDataType.*;
import static io.opentelemetry.sdk.metrics.data.MetricDataType.LONG_SUM;

import java.util.Set;

import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
public class MetricsIT extends MetricsTest {

    @Override
    protected Set<MetricToAssert> getJvmMetricsToAssert() {
        return Set.of(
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
                // From JMX, or from JFR with quarkus.otel.instrument.jvm-jfr-metrics=true
                new MetricToAssert("jvm.thread.count", "Number of executing platform threads.", "{thread}",
                        LONG_SUM)

        // Leaving this commented out to help with future improvements.

        // Not present on native: the memory pools report no maximum
        //                new MetricToAssert("jvm.memory.limit", "Measure of max obtainable memory.", "By", LONG_SUM),
        // Not present on native
        //                new MetricToAssert("jvm.gc.duration", "Duration of JVM garbage collection actions.", "s",
        //                        HISTOGRAM),
        // 0 on native from JMX. See JfrMetricsIT for the values from JFR
        //                new MetricToAssert("jvm.class.count", "Number of classes currently loaded.", "{class}",
        //                        LONG_SUM),
        //                new MetricToAssert("jvm.class.loaded", "Number of classes loaded since JVM start.", "{class}",
        //                        LONG_SUM),
        // Always 0 on native: a native executable does not unload classes
        //                new MetricToAssert("jvm.class.unloaded", "Number of classes unloaded since JVM start.",
        //                        "{class}", LONG_SUM),
        // Only with quarkus.otel.instrument.jvm-jfr-metrics=true, see JfrMetricsIT:
        // jvm.cpu.limit, jvm.cpu.longlock, jvm.cpu.context_switch, jvm.network.io, jvm.network.time,
        // jvm.system.cpu.utilization and jvm.memory.allocation
        );
    }
}

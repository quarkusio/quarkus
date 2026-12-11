package io.quarkus.it.opentelemetry;

import static io.opentelemetry.sdk.metrics.data.MetricDataType.DOUBLE_GAUGE;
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
                new MetricToAssert("jvm.cpu.count",
                        "Number of processors available to the Java virtual machine.", "{cpu}", LONG_SUM),
                new MetricToAssert("jvm.thread.count", "Number of executing platform threads.", "{thread}",
                        LONG_SUM),
                // Based on JFR events
                new MetricToAssert("jvm.system.cpu.utilization",
                        "Recent CPU utilization for the whole system as reported by the JVM.", "1", DOUBLE_GAUGE),
                new MetricToAssert("jvm.cpu.longlock", "Long lock times", "s", HISTOGRAM));
    }
}

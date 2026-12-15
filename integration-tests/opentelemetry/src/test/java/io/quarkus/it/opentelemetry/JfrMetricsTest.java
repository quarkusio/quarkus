package io.quarkus.it.opentelemetry;

import static io.opentelemetry.sdk.metrics.data.MetricDataType.DOUBLE_SUM;
import static io.opentelemetry.sdk.metrics.data.MetricDataType.HISTOGRAM;
import static io.opentelemetry.sdk.metrics.data.MetricDataType.LONG_SUM;

import java.util.Map;
import java.util.Set;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.junit.common.JdkUtil;

/**
 * Same as {@link MetricsTest}, with the JVM metrics based on JFR events enabled.
 */
@QuarkusTest
@TestProfile(JfrMetricsTest.JfrMetricsProfile.class)
public class JfrMetricsTest extends MetricsTest {

    @Override
    protected Set<MetricToAssert> getJvmMetricsToAssert() {
        Set<MetricToAssert> jvmMetrics = super.getJvmMetricsToAssert();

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

    public static class JfrMetricsProfile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.otel.instrument.jvm-jfr-metrics", "true");
        }
    }
}

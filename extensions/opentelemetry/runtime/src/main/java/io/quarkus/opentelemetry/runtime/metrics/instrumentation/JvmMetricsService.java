package io.quarkus.opentelemetry.runtime.metrics.instrumentation;

import java.util.ArrayList;
import java.util.List;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.runtimetelemetry.RuntimeTelemetry;
import io.opentelemetry.instrumentation.runtimetelemetry.RuntimeTelemetryBuilder;
import io.opentelemetry.instrumentation.runtimetelemetry.internal.Internal;
import io.quarkus.opentelemetry.runtime.config.build.OTelBuildConfig;
import io.quarkus.opentelemetry.runtime.config.runtime.OTelRuntimeConfig;
import io.quarkus.runtime.ImageMode;
import io.quarkus.runtime.Startup;

@Startup
@ApplicationScoped
public class JvmMetricsService {

    private final RuntimeTelemetry runtimeTelemetry;

    public JvmMetricsService(final OpenTelemetry openTelemetry, final OTelBuildConfig buildConfig,
            final OTelRuntimeConfig runtimeConfig) {

        // The JMX based metrics and the JFR based metrics are enabled independently
        boolean jmxMetrics = runtimeConfig.instrument().jvmMetrics();
        boolean jfrMetrics = buildConfig.instrument().jvmJfrMetrics();
        if (runtimeConfig.sdkDisabled() || (!jmxMetrics && !jfrMetrics)) {
            runtimeTelemetry = null;
            return;
        }

        RuntimeTelemetryBuilder builder = RuntimeTelemetry.builder(openTelemetry);
        if (!jmxMetrics) {
            Internal.setDisableJmx(builder, true);
        }

        // The JFR based metrics are opt-in because starting JFR increases the startup time.
        // Without a JFR selector the library never touches JFR.
        if (jfrMetrics) {
            // JMX metrics are emitted by default. The selectors below opt-in to the JFR based metrics
            // that complement them (they are OpenTelemetry metric names, wildcards allowed). The JFR
            // memory pool metrics are intentionally left out so that memory is sourced from JMX.
            List<String> includedJfrMetrics = new ArrayList<>(List.of(
                    "jvm.cpu.limit",
                    "jvm.cpu.longlock",
                    "jvm.network.*"));

            if (ImageMode.current().isNativeImage()) {
                // In native mode some of the JMX sourced metrics are not available, so their JFR
                // equivalents are enabled instead.
                includedJfrMetrics.add("jvm.thread.count");
                includedJfrMetrics.add("jvm.class.*");
                includedJfrMetrics.add("jvm.gc.duration");
                includedJfrMetrics.add("jvm.memory.allocation");
            } else {
                // A native executable has no jdk.ThreadContextSwitchRate event, so the metric would always be 0.
                // For the same reason, jvm.system.cpu.utilization is not enabled: there is no jdk.CPULoad event.
                includedJfrMetrics.add("jvm.cpu.context_switch");
            }

            Internal.setJfrMetrics(builder, IncludeExclude.builder()
                    .setIncluded(includedJfrMetrics)
                    .build());
            Internal.setUseLegacyJfrCpuCountMetric(builder, true);
        }

        runtimeTelemetry = builder.build();
    }

    @PreDestroy
    public void close() {
        if (runtimeTelemetry != null) {
            runtimeTelemetry.close();
        }
    }

}

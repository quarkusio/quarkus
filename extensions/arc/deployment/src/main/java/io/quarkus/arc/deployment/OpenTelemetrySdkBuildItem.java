package io.quarkus.arc.deployment;

import java.util.Optional;

import io.quarkus.builder.item.SimpleBuildItem;
import io.quarkus.runtime.RuntimeValue;

/**
 * @deprecated Use {@link io.quarkus.deployment.builditem.OpenTelemetrySdkBuildItem} instead.
 */
@Deprecated(forRemoval = true)
public final class OpenTelemetrySdkBuildItem extends SimpleBuildItem {

    private final boolean tracingBuildTimeEnabled;
    private final boolean metricsBuildTimeEnabled;
    private final boolean loggingBuildTimeEnabled;

    public OpenTelemetrySdkBuildItem(boolean tracingBuildTimeEnabled, boolean metricsBuildTimeEnabled,
            boolean loggingBuildTimeEnabled) {
        this.tracingBuildTimeEnabled = tracingBuildTimeEnabled;
        this.metricsBuildTimeEnabled = metricsBuildTimeEnabled;
        this.loggingBuildTimeEnabled = loggingBuildTimeEnabled;
    }

    /**
     * @return {@code true} if OpenTelemetry Tracing is enabled at build time
     */
    public boolean isTracingBuildTimeEnabled() {
        return tracingBuildTimeEnabled;
    }

    /**
     * @return {@code true} if OpenTelemetry Metrics is enabled at build time
     */
    public boolean isMetricsBuildTimeEnabled() {
        return metricsBuildTimeEnabled;
    }

    /**
     * @return {@code true} if OpenTelemetry Logging is enabled at build time
     */
    public boolean isLoggingBuildTimeEnabled() {
        return loggingBuildTimeEnabled;
    }

    /**
     * @return always {@code true}
     * @deprecated This build item no longer knows whether the SDK is disabled at run time. Read the
     *             {@code quarkus.otel.sdk.disabled} configuration property instead.
     */
    @Deprecated(since = "4.0", forRemoval = true)
    public RuntimeValue<Boolean> isRuntimeEnabled() {
        return new RuntimeValue<>(Boolean.TRUE);
    }

    /**
     * @return an empty {@link Optional} if the build item is absent, otherwise a value that is always {@code true}
     * @deprecated This build item no longer knows whether the SDK is disabled at run time. Check the presence of the
     *             build item and read the {@code quarkus.otel.sdk.disabled} configuration property instead.
     */
    @Deprecated(since = "4.0", forRemoval = true)
    public static Optional<RuntimeValue<Boolean>> isOtelSdkEnabled(Optional<OpenTelemetrySdkBuildItem> buildItem) {
        // optional is empty if the extension is disabled at build time
        return buildItem.isPresent() ? Optional.of(buildItem.get().isRuntimeEnabled()) : Optional.empty();
    }
}

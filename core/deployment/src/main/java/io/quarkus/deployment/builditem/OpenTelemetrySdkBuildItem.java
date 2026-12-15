package io.quarkus.deployment.builditem;

import java.util.Optional;

import io.quarkus.builder.item.SimpleBuildItem;
import io.quarkus.runtime.RuntimeValue;

/**
 * Indicates that the OpenTelemetry SDK is present and carries the build-time enabled state
 * for each telemetry signal (tracing, metrics, logging).
 * This can be used to decide if OTel instrumentation needs to be instantiated, or activated.
 * <p>
 * Whether the SDK is disabled at run time ({@code quarkus.otel.sdk.disabled}) is not carried by this build item.
 * <p>
 * Produced by the OpenTelemetry extension's deployment module. Other extensions should consume
 * it as an {@link Optional} so they still work when the OpenTelemetry extension is not on the
 * classpath.
 * <p>
 * The build-time flags reflect the following configuration properties:
 * <ul>
 * <li>{@code quarkus.otel.traces.enabled} — tracing (defaults to {@code true} when the SDK is enabled)</li>
 * <li>{@code quarkus.otel.metrics.enabled} — metrics (defaults to {@code false})</li>
 * <li>{@code quarkus.otel.logs.enabled} — logging (defaults to {@code false})</li>
 * </ul>
 * Each signal is only active when both its own flag <em>and</em> the top-level
 * {@code quarkus.otel.enabled} flag are {@code true}.
 *
 * <h2>Usage example</h2>
 *
 * <pre>{@code
 * &#64;BuildStep
 * void configureTracing(Optional<OpenTelemetrySdkBuildItem> otelSdk, ...) {
 *     if (otelSdk.isPresent() && otelSdk.get().isTracingBuildTimeEnabled()) {
 *         // register tracing integration
 *     }
 * }
 * }</pre>
 */
public final class OpenTelemetrySdkBuildItem extends SimpleBuildItem {

    /**
     * The name of the {@code INFRASTRUCTURE} service that sets up the Vert.x tracer of the OpenTelemetry extension.
     * <p>
     * A service ordered after this one with {@code after(OpenTelemetrySdkBuildItem.VERTX_TRACER_SERVICE)} gets its
     * Vert.x requests traced.
     */
    public static final String VERTX_TRACER_SERVICE = "io.quarkus.opentelemetry.setup-vertx-tracer";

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

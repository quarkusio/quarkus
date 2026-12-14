package io.quarkus.opentelemetry.runtime.config.build;

import io.quarkus.runtime.annotations.ConfigGroup;
import io.smallrye.config.WithDefault;

@ConfigGroup
public interface InstrumentBuildTimeConfig {

    /**
     * Enables instrumentation for gRPC.
     */
    @WithDefault("true")
    boolean grpc();

    /**
     * Enables instrumentation for Messaging.
     */
    @WithDefault("true")
    boolean messaging();

    /**
     * Enables instrumentation for REST Client backed by RESTEasy Classic.
     */
    @WithDefault("true")
    boolean resteasyClient();

    /**
     * Enables instrumentation for Quarkus REST.
     */
    @WithDefault("true")
    boolean rest();

    /**
     * Enables instrumentation for RESTEasy Classic.
     */
    @WithDefault("true")
    boolean resteasy();

    /**
     * Enables the JVM metrics that are collected from JFR (JDK Flight Recorder) events.
     * <p>
     * When enabled, the following metrics are added to the JMX based JVM metrics:
     * <ul>
     * <li>{@code jvm.cpu.context_switch}, {@code jvm.cpu.limit}, {@code jvm.cpu.longlock}, {@code jvm.network.io} and
     * {@code jvm.network.time};</li>
     * <li>in native mode only, {@code jvm.system.cpu.utilization} and {@code jvm.memory.allocation}, and the JFR versions
     * of {@code jvm.thread.count} and {@code jvm.class.*}, which replace the JMX ones.</li>
     * </ul>
     * In native mode, enabling this property also adds the {@code jfr} monitoring option to the native executable.
     * <p>
     * This property only has an effect when OpenTelemetry metrics are enabled. It is independent of
     * {@code quarkus.otel.instrument.jvm-metrics}, which controls the JMX based JVM metrics.
     */
    @WithDefault("false")
    boolean jvmJfrMetrics();

    // NOTE: agroal, graphql and scheduler have their own config properties

}

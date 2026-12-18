package io.quarkus.micrometer.runtime.binder.vertx;

import java.util.function.Consumer;

import io.quarkus.arc.Arc;
import io.quarkus.micrometer.runtime.binder.HttpBinderConfiguration;
import io.quarkus.micrometer.runtime.config.runtime.VertxEventBusConfig;
import io.quarkus.micrometer.runtime.export.exemplars.OpenTelemetryContextUnwrapper;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.RuntimeValue;
import io.quarkus.runtime.annotations.Recorder;
import io.vertx.core.VertxOptions;
import io.vertx.core.internal.VertxBootstrap;

@Recorder
public class VertxMeterBinderRecorder {

    static VertxMeterBinderAdapter binderAdapter = new VertxMeterBinderAdapter();
    static volatile HttpBinderConfiguration devModeConfig;

    private final RuntimeValue<VertxEventBusConfig> eventBusConfig;

    public VertxMeterBinderRecorder(RuntimeValue<VertxEventBusConfig> eventBusConfig) {
        this.eventBusConfig = eventBusConfig;
    }

    public Consumer<VertxBootstrap> configureMetricFactory() {
        return bootstrap -> {
            bootstrap.metricsFactory(binderAdapter);
        };
    }

    public Consumer<VertxOptions> configureMetricsOptions() {
        return options -> {
            options.setMetricsOptions(binderAdapter);
        };
    }

    /**
     * Gives the event bus metrics their address configuration, and starts the limit on address tag values over. It
     * runs on every start, dev-mode restarts included, before Vert.x is created or reused, so before any handler is
     * registered. The returned consumer does nothing: producing it is what orders this call before Vert.x.
     */
    public Consumer<VertxOptions> configureEventBusAddresses() {
        binderAdapter.configureEventBusAddresses(eventBusConfig.getValue());
        return new Consumer<>() {
            @Override
            public void accept(VertxOptions options) {
            }
        };
    }

    public void configureBinderAdapter() {
        HttpBinderConfiguration httpConfig = Arc.container().instance(HttpBinderConfiguration.class).get();
        OpenTelemetryContextUnwrapper openTelemetryContextUnwrapper = Arc.container()
                .instance(OpenTelemetryContextUnwrapper.class).get();
        if (LaunchMode.current() == LaunchMode.DEVELOPMENT) {
            if (devModeConfig == null) {
                // Create an object whose attributes we can update
                devModeConfig = httpConfig.unwrap();
                binderAdapter.initBinder(devModeConfig, openTelemetryContextUnwrapper);
            } else {
                // update config attributes
                devModeConfig.update(httpConfig);
            }
        } else {
            // unwrap the CDI bean (use POJO)
            binderAdapter.initBinder(httpConfig.unwrap(), openTelemetryContextUnwrapper);
        }
    }
}

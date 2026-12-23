package io.quarkus.opentelemetry.runtime.tracing.instrumentation.vertx;

import jakarta.inject.Singleton;

import io.quarkus.opentelemetry.runtime.config.runtime.OTelRuntimeConfig;
import io.quarkus.vertx.http.HttpServerConfigCustomizer;
import io.vertx.core.http.HttpServerConfig;
import io.vertx.core.http.ObservabilityConfig;
import io.vertx.core.tracing.TracingPolicy;

/**
 * Disables tracing in the management interface, unless the non-application URIs are traced. The paths of its endpoints
 * cannot be dropped by the sampler, because the main HTTP server may serve application endpoints in the same paths.
 */
@Singleton
public class ManagementInterfaceTracingCustomizer implements HttpServerConfigCustomizer {
    private final OTelRuntimeConfig runtimeConfig;

    public ManagementInterfaceTracingCustomizer(OTelRuntimeConfig runtimeConfig) {
        this.runtimeConfig = runtimeConfig;
    }

    @Override
    public void customizeManagementServer(HttpServerConfig config) {
        if (runtimeConfig.traces().suppressNonApplicationUris()) {
            ObservabilityConfig observability = config.getObservabilityConfig();
            if (observability == null) {
                observability = new ObservabilityConfig();
                config.setObservabilityConfig(observability);
            }
            observability.setTracingPolicy(TracingPolicy.IGNORE);
        }
    }
}

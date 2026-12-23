package io.quarkus.opentelemetry.runtime.config.runtime;

import java.util.List;
import java.util.Optional;

import io.quarkus.runtime.annotations.ConfigGroup;
import io.smallrye.config.WithDefault;
import io.smallrye.config.WithName;

@ConfigGroup
public interface TracesRuntimeConfig {

    /**
     * Suppress non-application uris from trace collection.
     * This will suppress tracing of `/q` endpoints.
     * If the management interface is enabled, none of its requests are traced.
     * <p>
     * Providing a custom {@code io.opentelemetry.sdk.trace.samplers.Sampler} CDI Bean
     * will ignore this setting.
     * <p>
     * This is a Quarkus specific property. Suppressing non-application uris is enabled by default.
     * <p>
     * Fallbacks to the legacy property <code>quarkus.opentelemetry.tracer.suppress-non-application-uris</code>
     * or defaults to `true`.
     */
    @WithName("suppress-non-application-uris")
    @WithDefault("true")
    Boolean suppressNonApplicationUris();

    /**
     * Comma-separated, suppress application uris from trace collection.
     * <p>
     * This will suppress all uris set by this property.
     * <p>
     * If you are using <code>quarkus.http.root-path</code>, you need to consider it when setting your uris, in
     * other words, you need to configure it using the root-path if necessary.
     */
    @WithName("suppress-application-uris")
    Optional<List<String>> suppressApplicationUris();

    /**
     * Include static resources from trace collection.
     * <p>
     * This is a Quarkus specific property. Include static resources is disabled by default. Providing a
     * custom {@code io.opentelemetry.sdk.trace.samplers.Sampler} CDI Bean will ignore this setting.
     * <p>
     * Fallbacks to the legacy property <code>quarkus.opentelemetry.tracer.include-static-resources</code>
     * or defaults to `false`.
     */
    @WithName("include-static-resources")
    @WithDefault("false")
    Boolean includeStaticResources();

    /**
     * Sampler ratio argument. Depends on the `quarkus.otel.traces.sampler` property,
     * when set to `traceidratio` or `parentbased_traceidratio`.
     * <p>
     * Accepts `double` compatible value between `0.0d` and `1.0d`, like `0.01d` or `0.5d`.
     * Where `0.0d` is 0% and drops all spans and `1.0d` is 100% and samples all spans.
     * <p>
     * This configuration is kept as a `String` to allow the flexible customization of
     * alternative samplers.
     */
    @WithName("sampler.arg")
    @WithDefault("0.1d")
    Optional<String> samplerArg();
}

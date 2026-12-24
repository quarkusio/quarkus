package io.quarkus.observability.devresource;

import java.util.Map;
import java.util.function.Function;

import io.quarkus.observability.common.config.ContainerConfig;
import io.quarkus.observability.common.config.ModulesConfiguration;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * Extends {@link io.quarkus.test.common.QuarkusTestResourceLifecycleManager}
 * so that classes implement both interfaces at the same time - simplifying testing.
 */
public interface DevResourceLifecycleManager<T extends ContainerConfig> extends QuarkusTestResourceLifecycleManager {

    // Put order constants here -- order by dependency

    int METRICS = 5000;
    int SCRAPER = 7500;
    int GRAFANA = 10000;
    int JAEGER = 20000;
    int OTEL = 20000;

    //----

    /**
     * Get resource's config from main observability configuration and extension catalog
     *
     * @param configuration main observability configuration
     * @param catalog observability catalog. If OpenTelemetry or Micrometer are enabled.
     * @return module's config
     */
    T config(ModulesConfiguration configuration, ExtensionsCatalog catalog);

    /**
     * Should we enable / start this dev resource.
     * e.g. we could already have actual service running
     * Each impl should provide its own reason on why it disabled dev service.
     *
     * @return true if ok to start new dev service, false otherwise
     */
    default boolean enable() {
        return true;
    }

    /**
     * Create container from config.
     *
     * @param config the config
     * @return container id
     */
    default Container<T> container(T config) {
        throw new IllegalStateException("Should be implemented!");
    }

    /**
     * Create container from config.
     *
     * @param config the config
     * @param root the all modules config
     * @return container id
     */
    default Container<T> container(T config, ModulesConfiguration root) {
        return container(config);
    }

    /**
     * Deduce current config from params.
     * If port are too dynamic / configured, it's hard to deduce,
     * since configuration is not part of the devservice state.
     * e.g. different ports then usual - Grafana UI is 3000, if you do not use 3000,
     * it's hard or impossible to know which port belongs to certain property.
     *
     * @return A map of system properties that should be set for the running dev-mode app
     */
    Map<String, String> config(int privatePort, String host, int publicPort);

    /**
     * Create a map of lazily created configs from dev resource.
     * e.g. endpoint urls, etc
     *
     * @param fn mapping function to lazily get properties map
     * @return map of configs provided by dev resource
     */
    default <S> Map<String, Function<S, String>> configProvider(Function<S, Map<String, String>> fn) {
        return Map.of();
    }

    /**
     * Additional info we want to log right after dev resource was started.
     * e.g. mounted files into testcontainer, etc
     */
    default void logInfo() {
    }

    /**
     * Called on every start of the application this dev resource was started for, once the application is bound to its
     * ports. A dev resource used as a test resource can get the endpoint with {@link #inject(TestInjector)} instead.
     *
     * @param endpoint the URL of the metrics endpoint of the application as seen from the host, or an empty string if
     *        the application is not listening on any port
     */
    default void metricsEndpointAvailable(String endpoint) {
    }

    /**
     * Called even before {@link #start()} so that the implementation can prepare itself
     * to be used as dev resource (as opposed to test resource which uses a different
     * init() method).
     */
    default void initDev() {
    }
}

package io.quarkus.stork;

import java.util.List;

import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.InjectableInstance;
import io.smallrye.stork.Stork;
import io.smallrye.stork.api.config.ServiceConfig;
import io.smallrye.stork.api.observability.ObservationCollector;
import io.vertx.core.Vertx;

/**
 * Initializes Stork at application startup.
 */
public class SmallRyeStorkRecorder {

    /**
     * Initializes Stork with the configured services.
     *
     * @param runtimeConfig the Stork configuration
     * @param vertx the Vert.x instance
     * @param arcContainer the container used to look up an {@link ObservationCollector}
     */
    public static void initialize(StorkConfiguration runtimeConfig, Vertx vertx, ArcContainer arcContainer) {
        List<ServiceConfig> serviceConfigs = StorkConfigUtil.toStorkServiceConfig(runtimeConfig);
        StorkConfigProvider.init(serviceConfigs);
        InjectableInstance<ObservationCollector> instance = arcContainer.select(ObservationCollector.class);
        if (instance.isResolvable()) {
            Stork.initialize(new QuarkusStorkObservableInfrastructure(vertx, instance.get()));
        } else {
            QuarkusStorkInfrastructure infrastructure = new QuarkusStorkInfrastructure(vertx);
            Stork.initialize(infrastructure);
        }
    }

}

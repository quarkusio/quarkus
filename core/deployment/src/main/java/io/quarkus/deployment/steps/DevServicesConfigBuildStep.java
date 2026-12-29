package io.quarkus.deployment.steps;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.jboss.logging.Logger;

import io.quarkus.deployment.IsDevServicesSupportedByLaunchMode;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.Produce;
import io.quarkus.deployment.builditem.CuratedApplicationContextBuildItem;
import io.quarkus.deployment.builditem.DevServicesAdditionalConfigBuildItem;
import io.quarkus.deployment.builditem.DevServicesLauncherConfigResultBuildItem;
import io.quarkus.deployment.builditem.DevServicesRegistryBuildItem;
import io.quarkus.deployment.builditem.DevServicesResultBuildItem;
import io.quarkus.deployment.builditem.RunTimeConfigurationDefaultBuildItem;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.smallrye.config.Config;

class DevServicesConfigBuildStep {

    private static final Logger log = Logger.getLogger(DevServicesConfigBuildStep.class);

    record PreviousDevServicesConfig(Map<String, String> config) {
    }

    @BuildStep
    @Produce(ServiceStartBuildItem.class)
    DevServicesLauncherConfigResultBuildItem setup(BuildProducer<RunTimeConfigurationDefaultBuildItem> runtimeConfig,
            List<DevServicesResultBuildItem> devServicesResultBuildItems,
            List<DevServicesAdditionalConfigBuildItem> devServicesAdditionalConfigBuildItems,
            CuratedApplicationContextBuildItem curatedApplicationContextBuildItem) {
        Map<String, String> newProperties = new HashMap<>();
        for (DevServicesResultBuildItem resultBuildItem : devServicesResultBuildItems) {
            newProperties.putAll(resultBuildItem.getConfig());
        }
        Config config = Config.get();
        //check if there are existing already started dev services
        //if there were no changes to the processors they don't produce config
        //so we merge existing config from previous runs
        //we also check the current config, as the dev service may have been disabled by explicit config
        PreviousDevServicesConfig previousConfig = curatedApplicationContextBuildItem
                .getContextObject(PreviousDevServicesConfig.class);
        if (previousConfig != null) {
            for (Map.Entry<String, String> entry : previousConfig.config().entrySet()) {
                if (!newProperties.containsKey(entry.getKey())
                        && config.getOptionalValue(entry.getKey(), String.class).isEmpty()) {
                    newProperties.put(entry.getKey(), entry.getValue());
                }
            }
        }
        curatedApplicationContextBuildItem.setContextObject(PreviousDevServicesConfig.class,
                new PreviousDevServicesConfig(newProperties));

        Map<String, String> newPropertiesWithAdditionalConfig = new HashMap<>(newProperties);
        var unmodifiableNewProperties = Collections.unmodifiableMap(newProperties);
        // On contrary to dev services config, "additional" config build items are
        // produced on each restart, so we don't want to remember them from one restart to the next.
        for (DevServicesAdditionalConfigBuildItem item : devServicesAdditionalConfigBuildItems) {
            newPropertiesWithAdditionalConfig.putAll(item.getConfigProvider().provide(unmodifiableNewProperties));
        }

        for (Map.Entry<String, String> entry : newPropertiesWithAdditionalConfig.entrySet()) {
            runtimeConfig.produce(new RunTimeConfigurationDefaultBuildItem(entry.getKey(), entry.getValue(), false));
        }
        return new DevServicesLauncherConfigResultBuildItem(Collections.unmodifiableMap(newPropertiesWithAdditionalConfig));
    }

    /**
     * The registry that starts the dev services is produced by quarkus-devservices-deployment. Without it, a dev service
     * declared with {@link DevServicesResultBuildItem#owned()} is never started.
     */
    @BuildStep(onlyIf = IsDevServicesSupportedByLaunchMode.class)
    @Produce(ServiceStartBuildItem.class)
    void warnAboutDevServicesThatCannotBeStarted(List<DevServicesResultBuildItem> devServicesResultBuildItems,
            Optional<DevServicesRegistryBuildItem> devServicesRegistry) {
        if (devServicesRegistry.isPresent()) {
            return;
        }
        String features = devServicesResultBuildItems.stream()
                .filter(DevServicesResultBuildItem::isStartable)
                .map(DevServicesResultBuildItem::getName)
                .distinct()
                .sorted()
                .collect(Collectors.joining(", "));
        if (!features.isEmpty()) {
            log.warn("The dev services of the following features will not be started: " + features
                    + ". The extensions that provide them must depend on io.quarkus:quarkus-devservices in the runtime module"
                    + " and on io.quarkus:quarkus-devservices-deployment in the deployment module");
        }
    }
}

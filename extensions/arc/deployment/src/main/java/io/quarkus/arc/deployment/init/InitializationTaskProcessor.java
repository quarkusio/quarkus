package io.quarkus.arc.deployment.init;

import java.util.List;

import io.quarkus.arc.deployment.SyntheticBeansRuntimeInitBuildItem;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.Consume;
import io.quarkus.deployment.builditem.InitTaskCompletedBuildItem;
import io.quarkus.runtime.init.InitRuntimeConfig;
import io.quarkus.runtime.init.InitializationTaskRecorder;

/**
 * A processor that is used to track all {@link io.quarkus.deployment.builditem.InitTaskCompletedBuildItem} in order to exit
 * once they are completed if
 * needed.
 */
public class InitializationTaskProcessor {

    @BuildStep
    @Consume(SyntheticBeansRuntimeInitBuildItem.class)
    void startApplicationInitializer(ServiceRegistrar reg,
            List<InitTaskCompletedBuildItem> initTaskCompletedBuildItems) {
        reg
                .forService("io.quarkus.arc.init-task")
                .atPhase(Phase.INIT)
                .require(InitRuntimeConfig.class)
                .afterBuildItem(SyntheticBeansRuntimeInitBuildItem.class)
                // exit once the initialization tasks are done, not while they are still running:
                // services start as soon as their own dependencies are satisfied, so consuming
                // InitTaskCompletedBuildItem in this build step does not order the service itself
                .afterBuildItem(InitTaskCompletedBuildItem.class)
                .onStart((ctx, config) -> InitializationTaskRecorder.exitIfNeeded(config));
    }
}

package io.quarkus.arc.deployment;

import java.util.List;

import io.quarkus.arc.deployment.spi.ArcServiceNames;
import io.quarkus.arc.runtime.ArcRecorder;
import io.quarkus.arc.runtime.BeanContainer;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.ApplicationStartBuildItem;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.shutdown.ShutdownBuildTimeConfig;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;

public class LifecycleEventsBuildStep {

    @BuildStep
    ApplicationStartBuildItem startupEvent(ServiceRegistrar reg,
            List<ServiceStartBuildItem> startList,
            List<SyntheticBeanBuildItem> syntheticBeans,
            BeanContainerBuildItem beanContainer,
            LaunchModeBuildItem launchMode, ArcConfig config,
            ShutdownBuildTimeConfig shutdownConfig) {
        LaunchMode mode = launchMode.getLaunchMode();
        boolean disableObservers = config.test().disableApplicationLifecycleObservers();
        boolean delayEnabled = shutdownConfig.delayEnabled();

        var builder = reg
                .forService(ArcServiceNames.STARTUP_EVENT)
                .after("io.quarkus.arc.executor")
                // the ShutdownEvent is fired from this service's stop handler, so it must be delivered while
                // the beans are all still alive — that is, before bean destruction begins
                .after(BeanContainer.BEANS_SERVICE)
                .afterBuildItem(SyntheticBeansRuntimeInitBuildItem.class)
                .afterBuildItem(ServiceStartBuildItem.class);

        // serviceValue() beans read from the service values map on first CDI access;
        // the startup event triggers bean creation, so it must wait for all backing services
        for (SyntheticBeanBuildItem bean : syntheticBeans) {
            Class<?> serviceType = bean.configurator().getServiceType();
            if (serviceType != null) {
                List<String> nameParts = bean.configurator().getServiceNameParts();
                if (nameParts == null || nameParts.isEmpty()) {
                    builder.after(serviceType);
                } else if (nameParts.size() == 1) {
                    builder.after(serviceType, nameParts.get(0));
                } else {
                    builder.after(serviceType, nameParts);
                }
            }
        }

        builder.onStart(ctx -> {
            List<Class<?>> mockBeanClasses = ArcRecorder.computeMockBeanClasses(mode, disableObservers);
            ArcRecorder.fireLifecycleEvent(new StartupEvent(), mockBeanClasses);
            if (delayEnabled) {
                // the graceful pre-shutdown phase runs before anything is torn down, so this is delivered
                // while the application is still serving requests
                ctx.onGracefulPreShutdown(ArcRecorder::fireShutdownDelayInitiated);
            }
            ctx.onStop(() -> ArcRecorder.performShutdown(mockBeanClasses));
        });

        return new ApplicationStartBuildItem();
    }

}

package io.quarkus.deployment.steps;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;

import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.ExecutorBuildItem;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedClassBuildItem;
import io.quarkus.runtime.ExecutorRecorder;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.QuarkusContextHandler;
import io.quarkus.runtime.ThreadPoolConfig;

/**
 * Registers the main thread pool as a service.
 */
public class ThreadPoolSetup {

    @BuildStep
    public ExecutorBuildItem createExecutor(ServiceRegistrar reg,
            LaunchModeBuildItem launchModeBuildItem) {
        LaunchMode launchMode = launchModeBuildItem.getLaunchMode();
        reg
                .forService(ScheduledExecutorService.class)
                .atPhase(Phase.INFRASTRUCTURE)
                .require(ThreadPoolConfig.class)
                .request(ThreadFactory.class)
                .request(QuarkusContextHandler.class)
                .onStart((ctx, config, threadFactoryOpt, contextHandlerOpt) -> {
                    ScheduledExecutorService executor = ExecutorRecorder.setupRunTime(
                            config,
                            launchMode,
                            threadFactoryOpt.orElse(null),
                            contextHandlerOpt.orElse(null));
                    return executor;
                });
        // The pool must outlive CDI bean destruction: bean destroyers and @PreDestroy callbacks may
        // submit blocking work to it, and application work still running on it must not be interrupted
        // while the resources it uses (data sources, clients, ...) are still open — an interrupted
        // @Transactional method would otherwise commit instead of rolling back. Because the ArC
        // container is a static-init service, the shutdown has to be one too: the runtime-init graph is
        // stopped in full before the static-init graph. before("io.quarkus.core.last-shutdown-tasks")
        // places this stop handler after that service, which the ArC container service is in turn
        // ordered after, so the pool is the very last thing to go.
        reg
                .forService("io.quarkus.core.thread-pool-shutdown")
                .atPhase(Phase.STATIC_INIT)
                .before("io.quarkus.core.last-shutdown-tasks")
                .onStart(ctx -> ctx.onStop(ExecutorRecorder::shutdownExecutor));
        return new ExecutorBuildItem(reg.getRecorderProxy(ScheduledExecutorService.class));
    }

    @BuildStep
    RuntimeInitializedClassBuildItem registerClasses() {
        // make sure that the config provider gets initialized only at run time
        return new RuntimeInitializedClassBuildItem(ExecutorRecorder.class.getName());
    }
}

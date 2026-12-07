package io.quarkus.deployment.steps;

import java.util.concurrent.ScheduledExecutorService;

import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.core.service.impl.LastShutdownTasks;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.runtime.ShutdownContext;

/**
 * Registers the static-init and runtime-init services that run global "last" shutdown tasks.
 */
public class LastShutdownTasksProcessor {

    /**
     * Runs global static-init "last" shutdown tasks collected via
     * {@link ShutdownContext#addLastShutdownTask(Runnable)}.
     * <p>
     * The ArcContainer service declares {@code after("io.quarkus.core.last-shutdown-tasks")}
     * so it stops before this service — bean destruction (and OTel flush etc.)
     * complete before static "last" tasks (like SmallRye Context Propagation cleanup) run.
     *
     * @param reg the service registrar
     */
    @BuildStep
    void registerLastShutdownTasks(ServiceRegistrar reg) {
        reg
                .forService("io.quarkus.core.last-shutdown-tasks")
                .atPhase(Phase.STATIC_INIT)
                .onStart(ctx -> {
                    ctx.onStop(() -> {
                        LastShutdownTasks.runRuntime();
                        LastShutdownTasks.runStatic();
                    });
                });
    }

    /**
     * Runs global runtime-init "last" shutdown tasks collected via
     * {@link ShutdownContext#addLastShutdownTask(Runnable)}.
     * <p>
     * When a static-init graph is present, {@link #registerLastShutdownTasks}
     * executes these tasks after Arc bean destruction. This service acts as a
     * fallback to ensure runtime tasks still run if there is no static graph.
     *
     * @param reg the service registrar
     */
    @BuildStep
    void registerRuntimeLastShutdownTasks(ServiceRegistrar reg) {
        reg
                .forService("io.quarkus.core.last-runtime-shutdown-tasks")
                .atPhase(Phase.INFRASTRUCTURE)
                .before(ScheduledExecutorService.class)
                .onStart(ctx -> {
                    ctx.onStop(() -> {
                        io.quarkus.runtime.Application app = io.quarkus.runtime.Application.currentApplication();
                        if (app == null || !app.hasStaticGraph()) {
                            LastShutdownTasks.runRuntime();
                        }
                    });
                });
    }
}

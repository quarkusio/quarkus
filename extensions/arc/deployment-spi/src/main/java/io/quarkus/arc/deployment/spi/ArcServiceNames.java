package io.quarkus.arc.deployment.spi;

/**
 * Names of the ArC void services that other extensions can order against, for example with
 * {@code ServiceBuilder#after(String)} or {@code ServiceBuilder#before(String)}.
 */
public final class ArcServiceNames {

    /**
     * The service that fires the CDI {@code StartupEvent} and the {@code @Startup} callbacks.
     */
    public static final String STARTUP_EVENT = "io.quarkus.arc.startup-event";

    private ArcServiceNames() {
    }
}

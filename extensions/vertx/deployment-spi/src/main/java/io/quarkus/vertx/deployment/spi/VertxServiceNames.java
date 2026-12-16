package io.quarkus.vertx.deployment.spi;

/**
 * Names of the Vert.x services that other extensions can depend on or order against.
 */
public final class VertxServiceNames {

    /**
     * The {@code java.util.function.IntSupplier} service providing the number of event loop threads.
     */
    public static final String EVENT_LOOP_COUNT = "io.quarkus.vertx.event-loop-count";

    private VertxServiceNames() {
    }
}

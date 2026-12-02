package io.quarkus.narayana.jta.deployment;

import io.quarkus.builder.item.EmptyBuildItem;

/**
 * Marker build item that indicates that the Narayana JTA extension has been initialized.
 */
public final class NarayanaInitBuildItem extends EmptyBuildItem {

    /**
     * The name of the {@code INFRASTRUCTURE} service that configures Narayana JTA.
     * <p>
     * The service applies the {@code quarkus.transaction-manager.*} runtime configuration
     * (node name, default timeout, reaper and object store) and terminates the transaction reaper on shutdown.
     * A service that uses transactions declares {@code after(NarayanaInitBuildItem.SETUP_SERVICE)}.
     */
    public static final String SETUP_SERVICE = "io.quarkus.narayana-jta.setup";
}

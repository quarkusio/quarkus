package io.quarkus.vertx.http.runtime.cors;

import java.util.Optional;
import java.util.function.Supplier;

import org.jboss.logging.Logger;

import io.quarkus.runtime.AddressResolver;
import io.quarkus.value.registry.ValueRegistry;
import io.quarkus.vertx.http.HttpServer;

/**
 * The origin of the management interface, or empty if the management interface is not bound to a TCP port, or not yet.
 */
public class ManagementOrigin implements Supplier<Optional<String>> {

    private static final Logger LOG = Logger.getLogger(ManagementOrigin.class);

    private static final String MANAGEMENT_REFERENCE = AddressResolver.SCHEME + "://" + HttpServer.VERTX_MANAGEMENT;

    private final ValueRegistry valueRegistry;

    public ManagementOrigin(ValueRegistry valueRegistry) {
        this.valueRegistry = valueRegistry;
    }

    @Override
    public Optional<String> get() {
        // Resolved in the same way as the links to the management interface, so the origin matches the one of the links
        return valueRegistry.get(HttpServer.HTTP_SERVER).getManagementAddress()
                .filter(address -> address.inet().isPresent())
                .map(address -> AddressResolver.resolve(name -> Optional.of(address), MANAGEMENT_REFERENCE).toString());
    }

    /**
     * Logs the origin, because it is allowed in addition to the origins of the CORS configuration.
     */
    public void logAllowed() {
        get().ifPresent(origin -> LOG.infof(
                "Cross-origin requests from the management interface (%s) to the main HTTP server are allowed in dev mode",
                origin));
    }
}

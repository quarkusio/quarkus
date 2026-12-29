package io.quarkus.vertx.http.runtime.cors;

import java.util.Optional;
import java.util.function.Supplier;

import org.jboss.logging.Logger;

import io.quarkus.runtime.AddressResolver;
import io.quarkus.vertx.http.HttpServer;

/**
 * The origin of the management interface, or empty if the management interface is not bound to a TCP port, or not yet.
 */
public class ManagementOrigin implements Supplier<Optional<String>> {

    private static final Logger LOG = Logger.getLogger(ManagementOrigin.class);

    private static final String MANAGEMENT_REFERENCE = AddressResolver.SCHEME + "://" + HttpServer.VERTX_MANAGEMENT;

    private volatile Optional<String> origin = Optional.empty();

    @Override
    public Optional<String> get() {
        return origin;
    }

    /**
     * Resolves the origin from the address that the management interface is listening on, and logs it, because it is
     * allowed in addition to the origins of the CORS configuration.
     * <p>
     * The origin is resolved only once, and not for each request, because the CORS filter may handle requests while the
     * application restarts in dev mode.
     */
    public void resolve(HttpServer httpServer) {
        // Resolved in the same way as the links to the management interface, so the origin matches the one of the links
        origin = httpServer.getManagementAddress()
                .filter(address -> address.inet().isPresent())
                .map(address -> AddressResolver.resolve(name -> Optional.of(address), MANAGEMENT_REFERENCE).toString());
        origin.ifPresent(o -> LOG.infof(
                "Cross-origin requests from the management interface (%s) to the main HTTP server are allowed in dev mode",
                o));
    }
}

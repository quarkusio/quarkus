package io.quarkus.observability.runtime;

import java.util.Map;
import java.util.Optional;

import io.quarkus.runtime.Address;
import io.quarkus.runtime.AddressResolver;

/**
 * Resolves where the running application serves its metrics.
 */
public final class MetricsEndpointResolver {
    private MetricsEndpointResolver() {
    }

    /**
     * Resolves the reference to the metrics endpoint, such as {@code quarkus://vertx-management/q/metrics}.
     *
     * @param addresses the addresses the application is bound to, by name
     * @param reference the reference to the metrics endpoint
     * @return the URL, or an empty string if the application is not listening on a port of the referenced server
     */
    public static String resolve(Map<String, Address> addresses, String reference) {
        try {
            return AddressResolver.resolve(name -> Optional.ofNullable(addresses.get(name)), reference).toString();
        } catch (IllegalStateException e) {
            // not bound, which must not prevent the application from starting
            return "";
        }
    }
}

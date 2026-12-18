package io.quarkus.vertx.http.runtime;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.jboss.logging.Logger;

import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.vertx.core.net.HostAndPort;
import io.vertx.ext.web.RoutingContext;

public final class HostValidationFilter implements RouteHandler {

    private static final Logger LOG = Logger.getLogger(HostValidationFilter.class);
    private static final int MAX_LOGGED_HOST_LENGTH = 30;
    private static final Set<String> LOCAL_HOSTNAMES = Set.of("localhost", "127.0.0.1", "[::1]");

    private final Set<String> allowedHosts;

    public HostValidationFilter(Set<String> allowedHosts) {
        Objects.requireNonNull(allowedHosts);
        if (allowedHosts.isEmpty()) {
            throw new IllegalStateException("A set of allowed hosts must not be empty");
        }
        this.allowedHosts = Set.copyOf(allowedHosts.stream().map(String::toLowerCase).collect(Collectors.toSet()));
    }

    /**
     * Create the host validation filter for an interface, based on its configuration.
     *
     * @param hostValidationConfig the host validation configuration of the interface (must not be {@code null})
     * @param quarkusHttpHost the host the interface is bound to (must not be {@code null})
     * @param managementRouter {@code true} for the management interface, {@code false} for the HTTP interface
     * @return the filter, or {@code null} if the interface requires no host validation
     * @throws ConfigurationException if allowed hosts and require-localhost are both configured
     */
    public static RouteHandler create(HostValidationConfig hostValidationConfig, String quarkusHttpHost,
            boolean managementRouter) {

        String interfaceName = managementRouter ? "management" : "http";

        // Allowing a localhost only is not permitted when a list of hosts is explicitly configured and vice versa
        if (hostValidationConfig.allowedHosts().isPresent()
                && !hostValidationConfig.allowedHosts().get().isEmpty()
                && hostValidationConfig.requireLocalhost().orElse(false)) {
            throw new ConfigurationException(
                    "'quarkus." + interfaceName
                            + ".host-validation.allowed-hosts' and 'quarkus." + interfaceName
                            + ".host-validation.require-localhost' are mutually exclusive properties.");
        }

        if (hostValidationConfig.allowedHosts().isPresent()
                && !hostValidationConfig.allowedHosts().get().isEmpty()) {
            LOG.debugf(
                    "HTTP Host header will be expected to match one of %d hosts configured with 'quarkus.%s.host-validation.allowed-hosts'",
                    hostValidationConfig.allowedHosts().get().size(), interfaceName);
            return new HostValidationFilter(hostValidationConfig.allowedHosts().get());
        }

        if (hostValidationConfig.requireLocalhost().isPresent()) {
            if (hostValidationConfig.requireLocalhost().get()) {
                LOG.debug("HTTP Host header will be expected to contain one of the valid localhost names only");
                return new HostValidationFilter(LOCAL_HOSTNAMES);
            }
            return null;
        }

        // When in prod or dev mode, require localhost if the host has a valid localhost name
        if ((LaunchMode.current().isProduction() || LaunchMode.current().isDev())
                && LOCAL_HOSTNAMES.contains(quarkusHttpHost)) {
            LOG.debugf("Enabling localhost name validation for the %s interface because the server is launched on localhost",
                    managementRouter ? "management" : "HTTP");
            return new HostValidationFilter(LOCAL_HOSTNAMES);
        }

        return null;
    }

    @Override
    public void handle(RoutingContext context) {
        HostAndPort authority = context.request().authority();
        if (authority == null || authority.host() == null) {
            LOG.debug("Request HTTP Host header is not available, Host Validation filter requires a valid HTTP Host header");
            endResponse(context);
            return;
        }

        if (!allowedHosts.contains(authority.host().toLowerCase())) {
            LOG.debugf("Request host %s rejected by the Host Validation filter", truncateHost(authority.host()));
            endResponse(context);
            return;
        }

        context.next();
    }

    private static String truncateHost(String host) {
        return host.length() > MAX_LOGGED_HOST_LENGTH ? (host.substring(0, MAX_LOGGED_HOST_LENGTH) + "...") : host;
    }

    private static void endResponse(RoutingContext context) {
        context.response().setStatusCode(400);
        context.response().end();
    }
}

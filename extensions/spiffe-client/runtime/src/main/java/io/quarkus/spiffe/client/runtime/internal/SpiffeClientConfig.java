package io.quarkus.spiffe.client.runtime.internal;

import java.net.URI;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.quarkus.runtime.configuration.TrimmedStringConverter;
import io.quarkus.spiffe.client.SpiffeClient;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithConverter;
import io.smallrye.config.WithDefault;

/**
 * Configuration for the SPIFFE Workload API client.
 */
@ConfigMapping(prefix = "quarkus.spiffe-client")
@ConfigRoot(phase = ConfigPhase.RUN_TIME)
public interface SpiffeClientConfig {

    /**
     * SPIFFE Workload Endpoint socket URI. Supports {@code unix://} for Unix Domain Socket
     * and {@code tcp://} for TCP transport as defined by the
     * <a href="https://github.com/spiffe/spiffe/blob/main/standards/SPIFFE_Workload_Endpoint.md">SPIFFE Workload
     * Endpoint</a> specification.
     * <p>
     * If not set, the standard {@code SPIFFE_ENDPOINT_SOCKET} environment variable is used as a fallback,
     * as defined by the
     * <a href="https://spiffe.io/docs/latest/spiffe-specs/spiffe_workload_endpoint/#4-locating-the-endpoint">
     * SPIFFE Workload Endpoint &sect;4 &ndash; Locating the Endpoint</a> specification.
     * <p>
     * Example values: {@code unix:///run/spire/sockets/agent.sock}, {@code tcp://127.0.0.1:8080}
     */
    @WithDefault("${SPIFFE_ENDPOINT_SOCKET:}")
    Optional<@WithConverter(SpiffeEndpointSocketConverter.class) URI> endpointSocket();

    /**
     * Default audience values that a SPIFFE JSON Web Token (JWT-SVID) is required to contain in its audience {@code aud} claim.
     * These audiences are supplied to the Workload API when no audiences are directly provided to
     * {@link SpiffeClient} methods for retrieving workload tokens.
     */
    Optional<Set<@WithConverter(TrimmedStringConverter.class) String>> audiences();

    /**
     * The duration after which a request to the SPIFFE Workload API times out.
     */
    @WithDefault("10s")
    Duration requestTimeout();

    /**
     * How often the client reloads an SVID that it keeps in memory from the SPIFFE Workload API.
     * <p>
     * The client keeps the X.509-SVID in memory once it has retrieved it.
     * From then on, it requests the X.509-SVID again every interval, so that a rotated X.509-SVID and an updated trust
     * bundle replace the kept ones.
     * A call also requests the X.509-SVID when the kept one has expired.
     * JWT-SVIDs are requested from the SPIFFE Workload API on every call.
     * <p>
     * As long as the reloads reach the SPIFFE Workload API, the interval also limits how long the client hands out an
     * X.509-SVID or a trust bundle that the SPIFFE Workload API no longer issues.
     * By default, the SPIRE Agent rotates an X.509-SVID when about half of its lifetime has passed, and SPIRE issues
     * X.509-SVIDs with a lifetime of one hour.
     * Keep the interval well below half of the X.509-SVID lifetime.
     * <p>
     * Set the interval to {@code 0} to turn the caching off.
     * Every call then requests the SVID from the SPIFFE Workload API.
     */
    @WithDefault("5m")
    Duration svidReloadInterval();
}

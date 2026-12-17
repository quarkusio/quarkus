package io.quarkus.vertx.http.runtime.cors;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * A CORS configuration with an additional origin, which enables CORS.
 * <p>
 * The additional origin may not be known when the configuration is created, so it is retrieved on each call to
 * {@link #origins()}, which {@link CORSFilter} calls for each request.
 */
public class AdditionalOriginCORSConfig implements CORSConfig {

    private final CORSConfig delegate;
    private final Supplier<Optional<String>> additionalOrigin;

    /**
     * @param delegate the CORS configuration to which the origin is added
     * @param additionalOrigin the additional origin, or empty if it is not known yet
     */
    public AdditionalOriginCORSConfig(CORSConfig delegate, Supplier<Optional<String>> additionalOrigin) {
        this.delegate = delegate;
        this.additionalOrigin = additionalOrigin;
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public Optional<List<String>> origins() {
        Optional<List<String>> configured = delegate.origins();
        if (CORSFilter.isOriginConfiguredWithWildcard(configured)) {
            return configured;
        }
        Optional<String> origin = additionalOrigin.get();
        if (origin.isEmpty()) {
            return configured;
        }
        List<String> origins = new ArrayList<>(configured.orElse(List.of()));
        origins.add(origin.get());
        return Optional.of(origins);
    }

    @Override
    public Optional<List<String>> methods() {
        return delegate.methods();
    }

    @Override
    public Optional<List<String>> headers() {
        return delegate.headers();
    }

    @Override
    public Optional<List<String>> exposedHeaders() {
        return delegate.exposedHeaders();
    }

    @Override
    public Optional<Duration> accessControlMaxAge() {
        return delegate.accessControlMaxAge();
    }

    @Override
    public Optional<Boolean> accessControlAllowCredentials() {
        return delegate.accessControlAllowCredentials();
    }

    @Override
    public boolean returnExactOrigins() {
        return delegate.returnExactOrigins();
    }

    @Override
    public boolean varyOrigin() {
        return delegate.varyOrigin();
    }
}

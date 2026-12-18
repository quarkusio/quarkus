package io.quarkus.spiffe.client.runtime.internal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.quarkus.runtime.configuration.ConfigurationException;
import io.vertx.core.Vertx;

class SpiffeClientImplTest {

    private static final String SVID_RELOAD_INTERVAL_PROPERTY = "quarkus.spiffe-client.svid-reload-interval";

    private static Vertx vertx;

    @BeforeAll
    static void startVertx() {
        vertx = Vertx.vertx();
    }

    @AfterAll
    static void closeVertx() throws Exception {
        vertx.close().await(Duration.ofSeconds(10));
    }

    @Test
    void negativeSvidReloadIntervalIsRejected() {
        assertThatThrownBy(() -> new SpiffeClientImpl(config(Duration.ofSeconds(-1)), vertx))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining(SVID_RELOAD_INTERVAL_PROPERTY)
                .hasMessageContaining("at least one millisecond");
    }

    @Test
    void svidReloadIntervalBelowOneMillisecondIsRejected() {
        // positive, but a timer cannot be scheduled with it
        assertThatThrownBy(() -> new SpiffeClientImpl(config(Duration.ofNanos(500_000)), vertx))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining(SVID_RELOAD_INTERVAL_PROPERTY)
                .hasMessageContaining("at least one millisecond");
    }

    @Test
    void zeroSvidReloadIntervalIsAccepted() {
        // SpiffeX509SvidTest shows that every call then reaches the Workload API
        assertThatCode(() -> new SpiffeClientImpl(config(Duration.ZERO), vertx).close()).doesNotThrowAnyException();
    }

    private static SpiffeClientConfig config(Duration svidReloadInterval) {
        return new SpiffeClientConfig() {

            @Override
            public Optional<URI> endpointSocket() {
                return Optional.of(URI.create("tcp://127.0.0.1:8080"));
            }

            @Override
            public Optional<Set<String>> audiences() {
                return Optional.empty();
            }

            @Override
            public Duration requestTimeout() {
                return Duration.ofSeconds(10);
            }

            @Override
            public Duration svidReloadInterval() {
                return svidReloadInterval;
            }
        };
    }
}

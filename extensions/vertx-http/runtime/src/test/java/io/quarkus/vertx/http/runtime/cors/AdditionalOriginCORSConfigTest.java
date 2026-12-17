package io.quarkus.vertx.http.runtime.cors;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class AdditionalOriginCORSConfigTest {

    private static final String ADDITIONAL = "http://localhost:9000";

    @Test
    void originIsAddedOnceKnown() {
        AtomicReference<String> origin = new AtomicReference<>();
        CORSConfig config = new AdditionalOriginCORSConfig(configured(Optional.of(List.of("http://allowed.com"))),
                () -> Optional.ofNullable(origin.get()));
        assertThat(config.enabled()).isTrue();
        assertThat(config.origins()).contains(List.of("http://allowed.com"));

        origin.set(ADDITIONAL);
        assertThat(config.origins()).contains(List.of("http://allowed.com", ADDITIONAL));
    }

    @Test
    void originIsAddedWithoutConfiguredOrigins() {
        CORSConfig config = new AdditionalOriginCORSConfig(configured(Optional.empty()), () -> Optional.of(ADDITIONAL));
        assertThat(config.origins()).contains(List.of(ADDITIONAL));
    }

    @Test
    void wildcardIsKept() {
        CORSConfig config = new AdditionalOriginCORSConfig(configured(Optional.of(List.of("*"))),
                () -> Optional.of(ADDITIONAL));
        assertThat(config.origins()).contains(List.of("*"));
    }

    private static CORSConfig configured(Optional<List<String>> origins) {
        CORSConfig config = Mockito.mock(CORSConfig.class);
        Mockito.when(config.origins()).thenReturn(origins);
        return config;
    }
}

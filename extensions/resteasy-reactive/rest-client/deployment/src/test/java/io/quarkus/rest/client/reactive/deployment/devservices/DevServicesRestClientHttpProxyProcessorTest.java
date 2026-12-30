package io.quarkus.rest.client.reactive.deployment.devservices;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.Closeable;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.deployment.builditem.CuratedApplicationShutdownBuildItem;
import io.quarkus.rest.client.reactive.spi.DevServicesRestClientProxyProvider;
import io.quarkus.rest.client.reactive.spi.RestClientHttpProxyBuildItem;

class DevServicesRestClientHttpProxyProcessorTest {

    @Test
    void providerSetUpByLiveReloadIsClosedWithTheApplication() {
        AtomicBoolean closed = new AtomicBoolean();
        DevServicesRestClientProxyProvider provider = new DevServicesRestClientProxyProvider() {
            @Override
            public String name() {
                return "test";
            }

            @Override
            public Closeable setup() {
                return () -> closed.set(true);
            }

            @Override
            public CreateResult create(RestClientHttpProxyBuildItem buildItem) {
                throw new UnsupportedOperationException();
            }
        };
        DevServicesRestClientHttpProxyProcessor processor = new DevServicesRestClientHttpProxyProcessor();
        List<DevServicesRestClientProxyProvider.BuildItem> providers = List
                .of(new DevServicesRestClientProxyProvider.BuildItem(provider));

        try (QuarkusClassLoader baseCl = QuarkusClassLoader.builder("rest-client-proxy-close-test",
                DevServicesRestClientHttpProxyProcessorTest.class.getClassLoader(), true).build()) {
            // the application starts without any proxy, and a live reload enables one
            processor.start(List.of(), providers, item -> {
            }, new CuratedApplicationShutdownBuildItem(baseCl, true));
            processor.start(List.of(new RestClientHttpProxyBuildItem("org.acme.Client", Optional.of("test"))), providers,
                    item -> {
                    }, new CuratedApplicationShutdownBuildItem(baseCl, false));
            assertThat(closed).isFalse();
        }
        assertThat(closed).isTrue();
    }
}

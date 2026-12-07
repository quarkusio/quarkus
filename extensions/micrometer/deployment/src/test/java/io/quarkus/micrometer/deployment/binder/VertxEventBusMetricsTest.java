package io.quarkus.micrometer.deployment.binder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.search.Search;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.mutiny.core.Vertx;
import io.vertx.mutiny.core.eventbus.MessageConsumer;

public class VertxEventBusMetricsTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withConfigurationResource("test-logging.properties")
            .overrideConfigKey("quarkus.otel.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .withEmptyApplication();

    final static SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @BeforeAll
    static void setRegistry() {
        Metrics.addRegistry(registry);
    }

    @AfterAll()
    static void removeRegistry() {
        Metrics.removeRegistry(registry);
    }

    @Inject
    Vertx vertx;

    private Search getMeter(String name, String address) {
        return registry.find(name).tags("address", address);
    }

    @Test
    void testEventBusMetrics() {
        var bus = vertx.eventBus();
        bus.consumer("address").handler(m -> {
            // ignored
        });
        bus.consumer("address").handler(m -> {
            // ignored
        });
        bus.<String> consumer("rpc").handler(m -> m.reply(m.body().toUpperCase()));

        bus.send("address", "a");
        bus.publish("address", "b");
        String resp = bus.<String> requestAndAwait("rpc", "hello").body();
        Assertions.assertEquals("HELLO", resp);

        Assertions.assertEquals(1, getMeter("eventBus.sent", "address").counter().count());
        Assertions.assertEquals(1, getMeter("eventBus.sent", "rpc").counter().count());
        Assertions.assertEquals(1, getMeter("eventBus.sent", "rpc").counter().getId().getTags().size());
        Assertions.assertEquals(1, getMeter("eventBus.published", "address").counter().count());

        Assertions.assertEquals(2, getMeter("eventBus.handlers", "address").gauge().value());
        Assertions.assertEquals(1, getMeter("eventBus.handlers", "rpc").gauge().value());
        Assertions.assertEquals(1, getMeter("eventBus.handlers", "rpc").gauge().getId().getTags().size());

        Assertions.assertEquals(0, getMeter("eventBus.discarded", "address").gauge().value());
        Assertions.assertEquals(0, getMeter("eventBus.discarded", "rpc").gauge().value());
        Assertions.assertEquals(1, getMeter("eventBus.discarded", "rpc").gauge().getId().getTags().size());

        Assertions.assertEquals(3, getMeter("eventBus.delivered", "address").gauge().value());
        Assertions.assertEquals(1, getMeter("eventBus.delivered", "rpc").gauge().value());
        Assertions.assertEquals(1, getMeter("eventBus.delivered", "rpc").gauge().getId().getTags().size());
    }

    @Test
    void testGaugesRemovedWhenLastHandlerUnregisters() {
        List<String> gauges = List.of("eventBus.handlers", "eventBus.delivered", "eventBus.discarded");
        var bus = vertx.eventBus();
        MessageConsumer<String> kept1 = bus.<String> consumer("kept").handler(m -> m.reply(m.body()));
        MessageConsumer<String> kept2 = bus.<String> consumer("kept").handler(m -> m.reply(m.body()));
        assertThat(bus.<String> requestAndAwait("kept", "hello").body()).isEqualTo("hello");

        for (int i = 0; i < 200; i++) {
            String address = "transient-" + i;
            MessageConsumer<String> consumer = bus.<String> consumer(address).handler(m -> m.reply(m.body()));
            assertThat(bus.<String> requestAndAwait(address, "hello").body()).isEqualTo("hello");
            assertThat(getMeter("eventBus.handlers", address).gauge().value()).isEqualTo(1);
            assertThat(getMeter("eventBus.delivered", address).gauge().value()).isEqualTo(1);

            consumer.unregisterAndAwait();
            for (String name : gauges) {
                assertThat(getMeter(name, address).gauge()).as(name + " for " + address).isNull();
            }
        }
        assertThat(registry.find("eventBus.handlers").gauges())
                .noneMatch(g -> g.getId().getTag("address").startsWith("transient-"));

        // An address that still has a handler keeps its gauges
        kept1.unregisterAndAwait();
        assertThat(getMeter("eventBus.handlers", "kept").gauge().value()).isEqualTo(1);
        assertThat(getMeter("eventBus.delivered", "kept").gauge().value()).isEqualTo(1);
        assertThat(getMeter("eventBus.discarded", "kept").gauge().value()).isEqualTo(0);

        // A removed address can be registered again, and its gauges start from scratch
        MessageConsumer<String> again = bus.<String> consumer("transient-0").handler(m -> m.reply(m.body()));
        assertThat(bus.<String> requestAndAwait("transient-0", "hello").body()).isEqualTo("hello");
        assertThat(getMeter("eventBus.handlers", "transient-0").gauge().value()).isEqualTo(1);
        assertThat(getMeter("eventBus.delivered", "transient-0").gauge().value()).isEqualTo(1);
        again.unregisterAndAwait();
        assertThat(getMeter("eventBus.handlers", "transient-0").gauge()).isNull();

        kept2.unregisterAndAwait();
        assertThat(getMeter("eventBus.handlers", "kept").gauge()).isNull();
    }
}

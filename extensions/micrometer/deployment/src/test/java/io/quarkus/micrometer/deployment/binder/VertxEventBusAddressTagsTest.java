package io.quarkus.micrometer.deployment.binder;

import static org.awaitility.Awaitility.await;

import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Metrics;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.vertx.ConsumeEvent;
import io.vertx.mutiny.core.eventbus.EventBus;
import io.vertx.mutiny.core.eventbus.MessageConsumer;

/**
 * The address controls apply to handlers registered while the application starts, and to per-request addresses.
 */
public class VertxEventBusAddressTagsTest {

    // Startup consumer on an address with a generated part, as a per-request consumer would use
    static final String STARTUP_ORDER = "orders.3f9a2c1e-0b7d-4c55-9e0a-1d2f3a4b5c6d";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withConfigurationResource("test-logging.properties")
            .overrideConfigKey("quarkus.otel.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.micrometer.binder.vertx.event-bus.match-patterns",
                    "orders[.][0-9a-f-]{36}=orders.{id}")
            .overrideConfigKey("quarkus.micrometer.binder.vertx.event-bus.ignore-patterns", "audit[.].*")
            .overrideConfigKey("quarkus.micrometer.binder.vertx.event-bus.max-address-tags", "50")
            .withApplicationRoot(jar -> jar.addClasses(Consumers.class));

    @Inject
    EventBus eventBus;

    @Test
    void startupAndPerRequestAddresses() {
        // a consumer per request, then request/reply: the reply goes to an internal __vertx.reply.<n> handler
        String order = "orders." + UUID.randomUUID();
        MessageConsumer<String> consumer = eventBus.<String> consumer(order).handler(message -> message.reply("ok"));
        Assertions.assertEquals("ok", eventBus.requestAndAwait(order, "order").body());
        consumer.unregisterAndAwait();

        Assertions.assertEquals("hello", eventBus.requestAndAwait("greeting", "you").body());
        eventBus.send(STARTUP_ORDER, "order");
        eventBus.send("audit.events", "audit");

        await().untilAsserted(() -> Assertions.assertEquals(2.0, Metrics.globalRegistry.find("eventBus.sent")
                .tag("address", "orders.{id}").counter().count()));
        // the startup consumer keeps the rewritten gauges
        Assertions.assertEquals(1.0, Metrics.globalRegistry.find("eventBus.handlers")
                .tag("address", "orders.{id}").gauge().value());
        Assertions.assertNotNull(Metrics.globalRegistry.find("eventBus.handlers")
                .tag("address", "greeting").gauge());

        for (Meter meter : Metrics.globalRegistry.getMeters()) {
            String address = meter.getId().getTag("address");
            if (address != null) {
                String id = meter.getId().toString();
                Assertions.assertFalse(address.startsWith("orders.") && !address.equals("orders.{id}"), id);
                Assertions.assertFalse(address.startsWith("audit."), id);
                Assertions.assertFalse(address.startsWith("__vertx."), id);
            }
        }
    }

    @ApplicationScoped
    public static class Consumers {

        @ConsumeEvent("greeting")
        String greeting(String name) {
            return "hello";
        }

        @ConsumeEvent(STARTUP_ORDER)
        void order(String message) {
        }

        @ConsumeEvent("audit.events")
        void audit(String message) {
        }
    }
}

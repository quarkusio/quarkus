package io.quarkus.micrometer.runtime.binder.vertx;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.micrometer.runtime.meters.Gauges;

public class VertxEventBusMetricsTest {

    private static final List<String> GAUGES = List.of("eventBus.handlers", "eventBus.delivered", "eventBus.discarded");

    SimpleMeterRegistry registry;
    VertxEventBusMetrics metrics;

    @BeforeEach
    public void init() {
        registry = new SimpleMeterRegistry();
        metrics = new VertxEventBusMetrics(registry, Tags.empty(), Gauges.longAdder());
    }

    @Test
    public void gaugesAreRemovedWhenLastHandlerUnregisters() {
        VertxEventBusMetrics.Handler kept1 = metrics.handlerRegistered("kept");
        VertxEventBusMetrics.Handler kept2 = metrics.handlerRegistered("kept");
        metrics.messageDelivered(kept1, true);
        metrics.messageDelivered(kept2, true);
        metrics.discardMessage(kept2, true, null);

        for (int i = 0; i < 1000; i++) {
            String address = "transient-" + i;
            VertxEventBusMetrics.Handler handler = metrics.handlerRegistered(address);
            metrics.messageDelivered(handler, true);
            Assertions.assertEquals(1, gauge("eventBus.handlers", address).value());
            Assertions.assertEquals(1, gauge("eventBus.delivered", address).value());
            metrics.handlerUnregistered(handler);
            for (String name : GAUGES) {
                Assertions.assertNull(registry.find(name).tag("address", address).gauge(), name + " " + address);
            }
        }

        // Unregistering one of two handlers keeps the gauges and their values
        metrics.handlerUnregistered(kept1);
        Assertions.assertEquals(1, gauge("eventBus.handlers", "kept").value());
        Assertions.assertEquals(2, gauge("eventBus.delivered", "kept").value());
        Assertions.assertEquals(1, gauge("eventBus.discarded", "kept").value());
        Assertions.assertEquals(3, registry.getMeters().size());
    }

    @Test
    public void addressCanBeRegisteredAgainAfterRemoval() {
        VertxEventBusMetrics.Handler handler = metrics.handlerRegistered("again");
        metrics.messageDelivered(handler, true);
        metrics.handlerUnregistered(handler);
        Assertions.assertNull(registry.find("eventBus.handlers").tag("address", "again").gauge());

        handler = metrics.handlerRegistered("again");
        Assertions.assertEquals(1, gauge("eventBus.handlers", "again").value());
        Assertions.assertEquals(0, gauge("eventBus.delivered", "again").value());
        metrics.messageDelivered(handler, true);
        Assertions.assertEquals(1, gauge("eventBus.delivered", "again").value());

        metrics.handlerUnregistered(handler);
        Assertions.assertTrue(registry.getMeters().isEmpty(), () -> registry.getMetersAsString());
    }

    @Test
    public void concurrentRegistrationOfSameAddress() throws Exception {
        int threads = 8;
        int iterations = 5000;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    for (int i = 0; i < iterations; i++) {
                        VertxEventBusMetrics.Handler handler = metrics.handlerRegistered("shared");
                        metrics.messageDelivered(handler, true);
                        metrics.handlerUnregistered(handler);
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(1, TimeUnit.MINUTES);
            }
        } finally {
            executor.shutdownNow();
        }

        Assertions.assertTrue(registry.getMeters().isEmpty(), () -> registry.getMetersAsString());

        // The address still works and its gauge reports the live handler
        VertxEventBusMetrics.Handler handler = metrics.handlerRegistered("shared");
        Assertions.assertEquals(1, gauge("eventBus.handlers", "shared").value());
        metrics.handlerUnregistered(handler);
        Assertions.assertTrue(registry.getMeters().isEmpty(), () -> registry.getMetersAsString());
    }

    private Gauge gauge(String name, String address) {
        return registry.get(name).tag("address", address).gauge();
    }
}

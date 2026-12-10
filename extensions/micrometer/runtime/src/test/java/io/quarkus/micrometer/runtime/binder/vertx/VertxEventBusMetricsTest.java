package io.quarkus.micrometer.runtime.binder.vertx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.micrometer.runtime.meters.Gauges;

class VertxEventBusMetricsTest {

    private static final String[] GAUGES = { "eventBus.handlers", "eventBus.delivered", "eventBus.discarded" };

    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final Gauges<LongAdder> gauges = Gauges.longAdder();

    private VertxEventBusMetrics newMetrics() {
        return new VertxEventBusMetrics(registry, Tags.empty(), gauges);
    }

    private Gauge gauge(String name, String address) {
        return registry.find(name).tags("address", address).gauge();
    }

    private Gauge gauge(String name) {
        return registry.find(name).gauge();
    }

    private void assertNoGauges() {
        for (String name : GAUGES) {
            assertNull(gauge(name), name);
        }
    }

    @Test
    void lastHandlerRemovesGauges() {
        VertxEventBusMetrics metrics = newMetrics();
        VertxEventBusMetrics.Handler first = metrics.handlerRegistered("a");
        VertxEventBusMetrics.Handler second = metrics.handlerRegistered("a");
        assertEquals(2, gauge("eventBus.handlers", "a").value());

        metrics.handlerUnregistered(first);
        assertEquals(1, gauge("eventBus.handlers", "a").value());

        metrics.handlerUnregistered(second);
        assertNoGauges();
    }

    @Test
    void returningAddressStartsFromZero() {
        VertxEventBusMetrics metrics = newMetrics();
        VertxEventBusMetrics.Handler handler = metrics.handlerRegistered("a");
        metrics.messageDelivered(handler, true);
        metrics.discardMessage(handler, true, null);
        metrics.handlerUnregistered(handler);

        metrics.handlerRegistered("a");
        assertEquals(1, gauge("eventBus.handlers", "a").value());
        assertEquals(0, gauge("eventBus.delivered", "a").value());
        assertEquals(0, gauge("eventBus.discarded", "a").value());
    }

    /**
     * A user meter filter that removes or rewrites the address tag, here {@code MeterFilter.ignoreTags("address")},
     * makes the gauges of different addresses share one id. They must add up, and must stay until the last handler
     * of any of those addresses is gone.
     */
    @Test
    void addressesSharingAGaugeIdThroughAFilter() {
        registry.config().meterFilter(MeterFilter.ignoreTags("address"));
        VertxEventBusMetrics metrics = newMetrics();

        VertxEventBusMetrics.Handler a = metrics.handlerRegistered("a");
        VertxEventBusMetrics.Handler b = metrics.handlerRegistered("b");
        assertEquals(2, gauge("eventBus.handlers").value());
        for (int i = 0; i < 3; i++) {
            metrics.messageDelivered(a, true);
        }
        for (int i = 0; i < 2; i++) {
            metrics.messageDelivered(b, true);
        }
        assertEquals(5, gauge("eventBus.delivered").value());

        metrics.handlerUnregistered(a);
        assertEquals(1, gauge("eventBus.handlers").value());
        assertEquals(5, gauge("eventBus.delivered").value());

        metrics.handlerUnregistered(b);
        assertNoGauges();

        a = metrics.handlerRegistered("a");
        assertEquals(1, gauge("eventBus.handlers").value());
        assertEquals(0, gauge("eventBus.delivered").value());

        metrics.handlerRegistered("c");
        assertEquals(2, gauge("eventBus.handlers").value());

        metrics.handlerUnregistered(a);
        assertEquals(1, gauge("eventBus.handlers").value());
        assertEquals(0, gauge("eventBus.delivered").value());
    }

    /**
     * Every event bus created with the Quarkus metrics factory shares the same gauge state. Quarkus runs one
     * measured Vert.x at a time today, so this guards against overlapping instances rather than a current case.
     */
    @Test
    void eventBusesSharingGaugeState() {
        VertxEventBusMetrics first = newMetrics();
        VertxEventBusMetrics second = newMetrics();

        VertxEventBusMetrics.Handler inFirst = first.handlerRegistered("a");
        VertxEventBusMetrics.Handler inSecond = second.handlerRegistered("a");
        assertEquals(2, gauge("eventBus.handlers", "a").value());

        first.handlerUnregistered(inFirst);
        assertEquals(1, gauge("eventBus.handlers", "a").value());

        second.handlerUnregistered(inSecond);
        assertNoGauges();
    }

    @Test
    void concurrentRegistrationsAndUnregistrations() throws InterruptedException {
        // A user filter makes "a" and "b" share their gauges. Two event buses sharing the gauge state are also
        // exercised, as a guard (see eventBusesSharingGaugeState).
        registry.config().meterFilter(MeterFilter.ignoreTags("address"));
        VertxEventBusMetrics first = newMetrics();
        VertxEventBusMetrics second = newMetrics();
        VertxEventBusMetrics.Handler keeper = first.handlerRegistered("a");

        int threads = 8;
        int iterations = 5_000;
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        List<Thread> workers = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            VertxEventBusMetrics metrics = t % 2 == 0 ? first : second;
            String address = t % 4 < 2 ? "a" : "b";
            Thread worker = new Thread(() -> {
                try {
                    start.await();
                    for (int i = 0; i < iterations; i++) {
                        VertxEventBusMetrics.Handler handler = metrics.handlerRegistered(address);
                        metrics.messageDelivered(handler, true);
                        metrics.handlerUnregistered(handler);
                    }
                } catch (Throwable e) {
                    failure.compareAndSet(null, e);
                }
            });
            worker.start();
            workers.add(worker);
        }
        start.countDown();
        for (Thread worker : workers) {
            worker.join();
        }

        assertNull(failure.get());
        assertEquals(1, gauge("eventBus.handlers").value());

        first.handlerUnregistered(keeper);
        assertNoGauges();
    }

    @Test
    void lateDeliveryAfterRemovalIsNotRecorded() {
        VertxEventBusMetrics metrics = newMetrics();
        VertxEventBusMetrics.Handler old = metrics.handlerRegistered("a");
        metrics.handlerUnregistered(old);

        metrics.messageDelivered(old, true);
        metrics.discardMessage(old, true, null);
        assertNoGauges();

        metrics.handlerRegistered("a");
        assertEquals(0, gauge("eventBus.delivered", "a").value());
        assertEquals(0, gauge("eventBus.discarded", "a").value());
    }

    @Test
    void closeReleasesOnlyItsOwnGauges() {
        VertxEventBusMetrics closing = newMetrics();
        VertxEventBusMetrics staying = newMetrics();
        closing.handlerRegistered("a");
        closing.handlerRegistered("only-closing");
        staying.handlerRegistered("a");

        closing.close();

        assertNull(gauge("eventBus.handlers", "only-closing"));
        assertNotNull(gauge("eventBus.handlers", "a"));
        assertEquals(1, gauge("eventBus.handlers", "a").value());
    }

    @Test
    void deniedGaugesLeaveNothingBehind() {
        registry.config().meterFilter(MeterFilter.denyNameStartsWith("eventBus"));
        VertxEventBusMetrics metrics = newMetrics();

        VertxEventBusMetrics.Handler handler = metrics.handlerRegistered("a");
        metrics.messageDelivered(handler, true);
        metrics.handlerUnregistered(handler);

        assertNoGauges();
    }
}

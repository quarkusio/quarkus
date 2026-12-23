package io.quarkus.micrometer.runtime.binder.vertx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.PatternSyntaxException;

import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.micrometer.runtime.config.runtime.VertxEventBusConfig;
import io.quarkus.micrometer.runtime.meters.Gauges;
import io.vertx.core.eventbus.ReplyFailure;

class VertxEventBusMetricsTest {

    private static final String[] GAUGES = { "eventBus.handlers", "eventBus.delivered", "eventBus.discarded" };

    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final Gauges<LongAdder> gauges = Gauges.longAdder();

    private final EventBusAddressNormalizer defaultAddresses = addresses(null, null, 100);

    private VertxEventBusMetrics newMetrics() {
        return newMetrics(defaultAddresses);
    }

    private VertxEventBusMetrics newMetrics(EventBusAddressNormalizer addresses) {
        return new VertxEventBusMetrics(registry, Tags.empty(), gauges, addresses);
    }

    private static EventBusAddressNormalizer addresses(List<String> match, List<String> ignore, int max) {
        EventBusAddressNormalizer addresses = new EventBusAddressNormalizer();
        addresses.configure(config(match, ignore, max));
        return addresses;
    }

    private static VertxEventBusConfig config(List<String> match, List<String> ignore, int max) {
        return new VertxEventBusConfig() {
            @Override
            public Optional<List<String>> matchPatterns() {
                return Optional.ofNullable(match);
            }

            @Override
            public Optional<List<String>> ignorePatterns() {
                return Optional.ofNullable(ignore);
            }

            @Override
            public int maxAddressTags() {
                return max;
            }
        };
    }

    private void assertNoMeters(String address) {
        assertEquals(0, registry.getMeters().stream()
                .filter(m -> address.equals(m.getId().getTag("address")))
                .count(), address);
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

    // A fresh address per request, the case that makes the address tag grow without bound
    private static final String ORDER_PATTERN = "orders\\.[0-9a-f-]{36}=orders.{id}";

    private static String orderAddress() {
        return "orders." + UUID.randomUUID();
    }

    @Test
    void matchPatternsRewriteEveryMeter() {
        VertxEventBusMetrics metrics = newMetrics(addresses(
                List.of(ORDER_PATTERN, "orders\\..*=orders.other", "invoices\\.(.*)=invoices.$1"), null, 100));
        String order = orderAddress();

        metrics.handlerRegistered(order);
        metrics.messageSent(order, false, true, false);
        metrics.messageSent(order, true, true, false);
        metrics.messageWritten(order, 10);
        metrics.messageRead(order, 10);
        metrics.replyFailure(order, ReplyFailure.TIMEOUT);
        metrics.handlerRegistered("invoices.2026");
        // the default @ConsumeEvent address: the bean class name
        metrics.handlerRegistered("org.acme.GreetingService");

        // the first matching pattern wins
        for (String name : GAUGES) {
            assertNotNull(gauge(name, "orders.{id}"), name);
        }
        assertEquals(1, registry.find("eventBus.sent").tags("address", "orders.{id}").counter().count());
        assertEquals(1, registry.find("eventBus.published").tags("address", "orders.{id}").counter().count());
        assertEquals(1, registry.find("eventBus.replyFailures").tags("address", "orders.{id}").counter().count());
        assertEquals(1, registry.find("eventBus.bytes.written").tags("address", "orders.{id}").summary().count());
        assertEquals(1, registry.find("eventBus.bytes.read").tags("address", "orders.{id}").summary().count());
        assertNoMeters(order);
        assertNoMeters("orders.other");
        // the replacement is literal
        assertNotNull(gauge("eventBus.handlers", "invoices.$1"));
        // an address that matches no pattern keeps its value
        assertNotNull(gauge("eventBus.handlers", "org.acme.GreetingService"));
    }

    @Test
    void rewrittenAddressesShareGauges() {
        VertxEventBusMetrics metrics = newMetrics(addresses(List.of(ORDER_PATTERN), null, 100));

        VertxEventBusMetrics.Handler first = metrics.handlerRegistered(orderAddress());
        VertxEventBusMetrics.Handler second = metrics.handlerRegistered(orderAddress());
        assertEquals(2, gauge("eventBus.handlers", "orders.{id}").value());

        metrics.handlerUnregistered(first);
        assertEquals(1, gauge("eventBus.handlers", "orders.{id}").value());

        metrics.handlerUnregistered(second);
        assertNoGauges();
    }

    @Test
    void ignoredAddressesAreNotMeasuredNorCounted() {
        // ignore patterns apply to the rewritten value
        VertxEventBusMetrics metrics = newMetrics(addresses(List.of(ORDER_PATTERN),
                List.of("orders\\.\\{id\\}", "health\\..*"), 1));
        String order = orderAddress();

        VertxEventBusMetrics.Handler handler = metrics.handlerRegistered(order);
        metrics.messageSent(order, false, true, false);
        metrics.messageWritten(order, 10);
        metrics.messageDelivered(handler, true);
        metrics.handlerRegistered("health.check");
        assertEquals(0, registry.getMeters().size());

        metrics.handlerUnregistered(handler);

        // the single allowed value is still free
        metrics.handlerRegistered("greeting");
        assertNotNull(gauge("eventBus.handlers", "greeting"));
    }

    @Test
    void addressLimit() {
        WarningRecorder warnings = new WarningRecorder();
        try {
            VertxEventBusMetrics metrics = newMetrics(addresses(null, null, 2));

            // reply handlers of request/reply are internal: never measured, never counted
            VertxEventBusMetrics.Handler reply = metrics.handlerRegistered("__vertx.reply.1");
            metrics.handlerUnregistered(reply);

            // an address whose gauges were removed still counts
            VertxEventBusMetrics.Handler greeting = metrics.handlerRegistered("greeting");
            metrics.handlerUnregistered(greeting);
            metrics.messageSent("org.acme.GreetingService", false, true, false);
            assertNoGauges();

            String first = orderAddress();
            String second = orderAddress();
            VertxEventBusMetrics.Handler order = metrics.handlerRegistered(first);
            metrics.messageDelivered(order, true);
            metrics.messageSent(first, false, true, false);
            metrics.messageSent(second, true, true, false);
            assertNoMeters(first);
            assertNoMeters(second);

            // known addresses keep recording, also with new tag combinations
            metrics.handlerRegistered("greeting");
            metrics.messageSent("org.acme.GreetingService", true, true, false);
            assertEquals(1, gauge("eventBus.handlers", "greeting").value());
            assertEquals(1, registry.find("eventBus.published").tags("address", "org.acme.GreetingService")
                    .counter().count());

            assertEquals(1, warnings.records.size());
        } finally {
            warnings.close();
        }
    }

    @Test
    void invalidPatterns() {
        VertxEventBusMetrics metrics = newMetrics(addresses(
                List.of("no-equals", "=orders", "[=orders", ORDER_PATTERN), null, 100));
        metrics.handlerRegistered(orderAddress());
        metrics.handlerRegistered("[");
        assertNotNull(gauge("eventBus.handlers", "orders.{id}"));
        assertNotNull(gauge("eventBus.handlers", "["));

        EventBusAddressNormalizer addresses = new EventBusAddressNormalizer();
        VertxEventBusConfig invalidIgnore = config(null, List.of("orders.["), 100);
        assertThrows(PatternSyntaxException.class, () -> addresses.configure(invalidIgnore));
    }

    /**
     * Every application start configures the addresses again, dev-mode restarts included, where Vert.x and the
     * metrics are reused.
     */
    @Test
    void reconfiguringStartsOver() {
        WarningRecorder warnings = new WarningRecorder();
        try {
            EventBusAddressNormalizer addresses = addresses(null, null, 1);
            VertxEventBusMetrics metrics = newMetrics(addresses);
            String first = orderAddress();
            String second = orderAddress();
            metrics.messageSent(first, false, true, false);
            metrics.messageSent(second, false, true, false);
            assertNoMeters(second);
            assertEquals(1, warnings.records.size());

            addresses.configure(config(List.of(ORDER_PATTERN), null, 1));

            // the new pattern applies, and the address measured before no longer counts
            metrics.messageSent(second, false, true, false);
            assertEquals(1, registry.find("eventBus.sent").tags("address", "orders.{id}").counter().count());
            metrics.handlerRegistered("greeting");
            assertNull(gauge("eventBus.handlers", "greeting"));
            assertEquals(2, warnings.records.size());
        } finally {
            warnings.close();
        }
    }

    /** Records the warnings of the address normalizer until closed */
    private static final class WarningRecorder extends Handler {
        private final Logger logger = Logger.getLogger(EventBusAddressNormalizer.class.getName());
        final List<LogRecord> records = new CopyOnWriteArrayList<>();

        WarningRecorder() {
            logger.addHandler(this);
        }

        @Override
        public void publish(LogRecord record) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                records.add(record);
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
            logger.removeHandler(this);
        }
    }
}

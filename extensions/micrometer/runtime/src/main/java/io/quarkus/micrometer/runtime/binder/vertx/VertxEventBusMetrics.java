package io.quarkus.micrometer.runtime.binder.vertx;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiFunction;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.quarkus.micrometer.runtime.meters.Gauges;
import io.vertx.core.eventbus.Message;
import io.vertx.core.eventbus.ReplyFailure;
import io.vertx.core.spi.metrics.EventBusMetrics;

public class VertxEventBusMetrics implements EventBusMetrics<VertxEventBusMetrics.Handler> {

    private final Tags tags;
    private final MeterRegistry registry;
    private final Handler ignored;
    private final Gauges<LongAdder> gauges;
    private final EventBusAddressNormalizer addresses;

    /**
     * Addresses with at least one live handler in this event bus. Every change to an entry happens inside
     * {@code compute} for its address, so a registration and the unregistration of the last handler of the same
     * address never interleave. Those {@code compute} calls may acquire or release gauges, never the reverse.
     */
    private final ConcurrentMap<String, Handler> handlers = new ConcurrentHashMap<>();
    private final BiFunction<String, Handler, Handler> registerHandler = new BiFunction<>() {
        @Override
        public Handler apply(String address, Handler handler) {
            if (handler == null) {
                handler = new Handler(address);
            }
            handler.increment();
            return handler;
        }
    };
    private final BiFunction<String, Handler, Handler> closeHandler = new BiFunction<>() {
        @Override
        public Handler apply(String address, Handler handler) {
            handler.releaseAll();
            return null;
        }
    };

    private final Meter.MeterProvider<Counter> published;
    private final Meter.MeterProvider<Counter> sent;
    private final Meter.MeterProvider<DistributionSummary> written;
    private final Meter.MeterProvider<DistributionSummary> read;
    private final Meter.MeterProvider<Counter> replyFailures;
    private final Meter.MeterProvider<Counter> scheduled;

    VertxEventBusMetrics(MeterRegistry registry, Tags tags, Gauges<LongAdder> gauges,
            EventBusAddressNormalizer addresses) {
        this.registry = registry;
        this.tags = tags;
        this.ignored = new Handler();
        this.gauges = gauges;
        this.addresses = addresses;

        published = Counter.builder("eventBus.published")
                .description("Number of messages published to the event bus")
                .withRegistry(registry);
        sent = Counter.builder("eventBus.sent")
                .description("Number of messages sent to the event bus")
                .withRegistry(registry);
        written = DistributionSummary.builder("eventBus.bytes.written")
                .description("Track the number of bytes written to the distributed event bus")
                .withRegistry(registry);
        read = DistributionSummary.builder("eventBus.bytes.read")
                .description("The number of bytes read from the distributed event bus")
                .withRegistry(registry);
        replyFailures = Counter.builder("eventBus.replyFailures")
                .description("Count the number of reply failure")
                .withRegistry(registry);
        scheduled = Counter.builder("eventBus.scheduled")
                .description("Number of messages scheduled for processing")
                .withRegistry(registry);
    }

    @Override
    public Handler handlerRegistered(String address) {
        String normalized = addresses.normalize(address);
        if (normalized == null) {
            // Internal, ignored or over the limit
            return ignored;
        }
        // Handlers of addresses rewritten to the same value share their state
        return handlers.compute(normalized, registerHandler);
    }

    @Override
    public void handlerUnregistered(Handler handler) {
        if (isValid(handler)) {
            // Vert.x gives back what handlerRegistered returned, once per registration
            handlers.computeIfPresent(handler.address, handler.unregister);
        }
    }

    @Override
    public void scheduleMessage(Handler handler, boolean local) {
        if (isValid(handler)) {
            scheduled.withTags(this.tags.and("address", handler.address, "side", local ? "local" : "remote"))
                    .increment();
        }
    }

    @Override
    public void messageDelivered(Handler handler, boolean local) {
        if (isValid(handler)) {
            handler.delivered();
        }
    }

    @Override
    public void discardMessage(Handler handler, boolean local, Message<?> msg) {
        if (isValid(handler)) {
            handler.discarded();
        }
    }

    @Override
    public void messageSent(String address, boolean publish, boolean local, boolean remote) {
        String normalized = addresses.normalize(address);
        if (normalized != null) {
            if (publish) {
                published.withTags(this.tags.and("address", normalized)).increment();
            } else {
                sent.withTags(this.tags.and("address", normalized)).increment();
            }
        }
    }

    @Override
    public void messageWritten(String address, int numberOfBytes) {
        String normalized = addresses.normalize(address);
        if (normalized != null) {
            written.withTags(this.tags.and("address", normalized)).record(numberOfBytes);
        }
    }

    @Override
    public void messageRead(String address, int numberOfBytes) {
        String normalized = addresses.normalize(address);
        if (normalized != null) {
            read.withTags(this.tags.and("address", normalized)).record(numberOfBytes);
        }
    }

    @Override
    public void replyFailure(String address, ReplyFailure failure) {
        String normalized = addresses.normalize(address);
        if (normalized != null) {
            replyFailures
                    .withTags(this.tags.and("address", normalized, "failure", failure.name()))
                    .increment();
        }
    }

    @Override
    public void close() {
        // The event bus unregisters its handlers before closing its metrics, so this normally finds nothing
        for (String address : handlers.keySet()) {
            handlers.computeIfPresent(address, closeHandler);
        }
    }

    private static boolean isValid(Handler handler) {
        return handler != null && handler.address != null;
    }

    class Handler {
        private final String address;
        private final Gauges.Lease<LongAdder> count;
        private final Gauges.Lease<LongAdder> delivered;
        private final Gauges.Lease<LongAdder> discarded;
        private final BiFunction<String, Handler, Handler> unregister;
        // Live handlers on this address in this event bus. Only read and changed inside handlers' compute for the
        // address. The count gauge can't be used for this: other addresses may share its id.
        private int registrations;

        // The handler returned for addresses that are not measured
        Handler() {
            this.address = null;
            this.count = null;
            this.delivered = null;
            this.discarded = null;
            this.unregister = null;
        }

        Handler(String address) {
            this.address = address;
            this.count = gauges.builder("eventBus.handlers", LongAdder::longValue)
                    .description("Number of handlers per address")
                    .tags(tags.and("address", address))
                    .acquire(registry);

            this.delivered = gauges.builder("eventBus.delivered", LongAdder::longValue)
                    .description("Number of messages delivered")
                    .tags(tags.and("address", address))
                    .acquire(registry);

            this.discarded = gauges.builder("eventBus.discarded", LongAdder::longValue)
                    .description("Number of messages discarded")
                    .tags(tags.and("address", address))
                    .acquire(registry);

            this.unregister = new BiFunction<>() {
                @Override
                public Handler apply(String key, Handler current) {
                    if (current != Handler.this) {
                        // this handler was already released
                        return current;
                    }
                    decrement();
                    if (registrations > 0) {
                        return current;
                    }
                    release();
                    return null;
                }
            };
        }

        void increment() {
            registrations++;
            count.gaugeValue().increment();
        }

        void decrement() {
            registrations--;
            count.gaugeValue().decrement();
        }

        void releaseAll() {
            count.gaugeValue().add(-registrations);
            registrations = 0;
            release();
        }

        private void release() {
            gauges.release(count);
            gauges.release(delivered);
            gauges.release(discarded);
        }

        public void delivered() {
            // May run after the handler was released: the value is then no longer read, unless another address
            // still shares its gauge
            delivered.gaugeValue().increment();
        }

        public void discarded() {
            discarded.gaugeValue().increment();
        }
    }
}

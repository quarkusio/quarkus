package io.quarkus.micrometer.runtime.binder.vertx;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.quarkus.micrometer.runtime.meters.GaugeBuilder;
import io.quarkus.micrometer.runtime.meters.Gauges;
import io.vertx.core.eventbus.Message;
import io.vertx.core.eventbus.ReplyFailure;
import io.vertx.core.spi.metrics.EventBusMetrics;

public class VertxEventBusMetrics implements EventBusMetrics<VertxEventBusMetrics.Handler> {

    private final Tags tags;
    private final MeterRegistry registry;
    private final Handler ignored;
    private final Gauges<LongAdder> gauges;

    private Map<String, Handler> handlers = new ConcurrentHashMap<>();

    private final Meter.MeterProvider<Counter> published;
    private final Meter.MeterProvider<Counter> sent;
    private final Meter.MeterProvider<DistributionSummary> written;
    private final Meter.MeterProvider<DistributionSummary> read;
    private final Meter.MeterProvider<Counter> replyFailures;
    private final Meter.MeterProvider<Counter> scheduled;

    VertxEventBusMetrics(MeterRegistry registry, Tags tags, Gauges<LongAdder> gauges) {
        this.registry = registry;
        this.tags = tags;
        this.ignored = new Handler(null);
        this.gauges = gauges;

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

    private static boolean isInternal(String address) {
        return address.startsWith("__vertx.");
    }

    @Override
    public Handler handlerRegistered(String address) {
        if (isInternal(address)) {
            // Ignore internal metrics
            return ignored;
        }
        // Atomic per address, so that it cannot interleave with the removal in handlerUnregistered
        return handlers.compute(address, (a, h) -> (h == null ? new Handler(a) : h).increment());
    }

    @Override
    public void handlerUnregistered(Handler handler) {
        if (isValid(handler)) {
            handlers.computeIfPresent(handler.address, (a, h) -> {
                if (h.decrement()) {
                    // Last handler of this address is gone, drop its gauges so transient addresses do not leak
                    h.removeGauges();
                    return null;
                }
                return h;
            });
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
        if (!isInternal(address)) {
            if (publish) {
                published.withTags(this.tags.and("address", address)).increment();
            } else {
                sent.withTags(this.tags.and("address", address)).increment();
            }
        }
    }

    @Override
    public void messageWritten(String address, int numberOfBytes) {
        if (!isInternal(address)) {
            written.withTags(this.tags.and("address", address)).record(numberOfBytes);
        }
    }

    @Override
    public void messageRead(String address, int numberOfBytes) {
        if (!isInternal(address)) {
            read.withTags(this.tags.and("address", address)).record(numberOfBytes);
        }
    }

    @Override
    public void replyFailure(String address, ReplyFailure failure) {
        if (!isInternal(address)) {
            replyFailures
                    .withTags(this.tags.and("address", address, "failure", failure.name()))
                    .increment();
        }
    }

    @Override
    public void close() {
    }

    private static boolean isValid(Handler handler) {
        return handler != null && handler.address != null;
    }

    class Handler {
        private final String address;
        private final LongAdder count;
        private final LongAdder delivered;
        private final LongAdder discarded;
        private final List<Meter.Id> gaugeIds;

        Handler(String address) {
            if (address == null) {
                this.address = null;
                this.count = null;
                this.delivered = null;
                this.discarded = null;
                this.gaugeIds = List.of();
                return;
            }

            this.address = address;
            this.gaugeIds = new ArrayList<>(3);
            this.count = registerGauge("eventBus.handlers", "Number of handlers per address");
            this.delivered = registerGauge("eventBus.delivered", "Number of messages delivered");
            this.discarded = registerGauge("eventBus.discarded", "Number of messages discarded");
        }

        private LongAdder registerGauge(String name, String description) {
            GaugeBuilder<LongAdder> builder = gauges.builder(name, LongAdder::longValue)
                    .description(description)
                    .tags(tags.and("address", address));
            LongAdder value = builder.register(registry);
            gaugeIds.add(builder.id());
            return value;
        }

        void removeGauges() {
            for (Meter.Id id : gaugeIds) {
                gauges.remove(registry, id);
            }
        }

        public Handler increment() {
            count.increment();
            return this;
        }

        public boolean decrement() {
            count.decrement();
            return count.longValue() == 0;
        }

        public void delivered() {
            delivered.increment();
        }

        public void discarded() {
            discarded.increment();
        }
    }
}

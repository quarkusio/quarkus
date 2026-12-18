package io.quarkus.micrometer.runtime.meters;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;

public class Gauges<T> {

    private final ConcurrentMap<Meter.Id, T> map;
    private final Supplier<T> factory;
    /**
     * Gauges obtained with {@link GaugeBuilder#acquire(MeterRegistry)}, keyed by the id the registry returned (after
     * meter filters). Every change to an entry happens inside {@code compute} for its id, so acquiring and releasing
     * the same id never interleave, while different ids don't contend.
     */
    private final ConcurrentMap<Meter.Id, Lease<T>> leases = new ConcurrentHashMap<>();

    private Gauges(Supplier<T> factory) {
        this.map = new ConcurrentHashMap<>();
        this.factory = factory;
    }

    public static Gauges<LongAdder> longAdder() {
        return new Gauges<>(LongAdder::new);
    }

    public static Gauges<AtomicInteger> atomicInteger() {
        return new Gauges<>(AtomicInteger::new);
    }

    public static <T> Gauges<T> of(Supplier<T> factory) {
        return new Gauges<>(factory);
    }

    public GaugeBuilder<T> builder(String name, ToDoubleFunction<T> func) {
        return new GaugeBuilder<>(name, this, map, factory, func);
    }

    Lease<T> acquire(Gauge.Builder<Supplier<Number>> builder, GaugeSupplier<T> gaugeSupplier, MeterRegistry registry) {
        // Register first to learn the id after filters. Always register: the gauge may have been removed from the
        // registry by someone else (dev mode drops all meters on restart), and registering an existing id returns
        // the existing gauge.
        Meter.Id meterId = builder.register(registry).getId();
        gaugeSupplier.setId(meterId);
        return leases.compute(meterId, (id, lease) -> {
            if (lease == null) {
                // The last use may have been released, and the gauge removed, since it was registered above
                builder.register(registry);
                lease = new Lease<>(id, map.computeIfAbsent(id, k -> factory.get()), registry);
            }
            lease.users++;
            return lease;
        });
    }

    /**
     * Gives back one use of a gauge obtained with {@link GaugeBuilder#acquire(MeterRegistry)}. Each acquire must be
     * released at most once. When the last use of its id is given back, the gauge is removed from the registry and its
     * value is dropped, so a later acquire starts from a fresh value.
     * <p>
     * Only meant for gauges that are always acquired: if a gauge registered with
     * {@link GaugeBuilder#register(MeterRegistry)} ends up with the same id (for example because a meter filter
     * rewrites both to the same id), it is removed as well.
     */
    public void release(Lease<T> lease) {
        leases.computeIfPresent(lease.id, (key, current) -> {
            if (current != lease) {
                // already fully released, and acquired again since
                return current;
            }
            if (--current.users > 0) {
                return current;
            }
            map.remove(key, current.gaugeValue);
            current.registry.remove(key);
            return null;
        });
    }

    // visible for testing
    boolean isEmpty() {
        return leases.isEmpty() && map.isEmpty();
    }

    /**
     * One shared use count of a gauge id, see {@link GaugeBuilder#acquire(MeterRegistry)}.
     */
    public static final class Lease<T> {
        private final Meter.Id id;
        private final T gaugeValue;
        private final MeterRegistry registry;
        // only read and changed inside Gauges.leases compute for this id
        private int users;

        private Lease(Meter.Id id, T gaugeValue, MeterRegistry registry) {
            this.id = id;
            this.gaugeValue = gaugeValue;
            this.registry = registry;
        }

        public Meter.Id id() {
            return id;
        }

        /**
         * @return the value backing the gauge, shared by every use of the same id
         */
        public T gaugeValue() {
            return gaugeValue;
        }
    }
}

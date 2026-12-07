package io.quarkus.micrometer.runtime.meters;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;

public class Gauges<T> {

    private final ConcurrentMap<Meter.Id, T> map;
    private final Supplier<T> factory;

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
        return new GaugeBuilder<>(name, map, factory, func);
    }

    /**
     * Removes the gauge with the given id from the registry and drops its backing value.
     * A later registration of the same id starts with a new value from the factory.
     *
     * @param registry the registry the gauge was registered with
     * @param id the id of the registered gauge, see {@link GaugeBuilder#id()}
     */
    public void remove(MeterRegistry registry, Meter.Id id) {
        registry.remove(id);
        map.remove(id);
    }
}

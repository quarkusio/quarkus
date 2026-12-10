package io.quarkus.micrometer.runtime.meters;

import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;

public class GaugeBuilder<T> {

    private final GaugeSupplier<T> gaugeSupplier;
    private final Gauge.Builder<Supplier<Number>> builder;
    private final ConcurrentMap<Meter.Id, T> map;
    private final Supplier<T> factory;
    private final Gauges<T> gauges;

    GaugeBuilder(String name, ConcurrentMap<Meter.Id, T> map,
            Supplier<T> factory, ToDoubleFunction<T> func) {
        this(name, null, map, factory, func);
    }

    GaugeBuilder(String name, Gauges<T> gauges, ConcurrentMap<Meter.Id, T> map,
            Supplier<T> factory, ToDoubleFunction<T> func) {
        this.gaugeSupplier = new GaugeSupplier<>(map, func);
        this.builder = Gauge.builder(name, gaugeSupplier);
        this.map = map;
        this.factory = factory;
        this.gauges = gauges;
    }

    public GaugeBuilder<T> description(String description) {
        builder.description(description);
        return this;
    }

    public GaugeBuilder<T> tags(Iterable<Tag> tags) {
        builder.tags(tags);
        return this;
    }

    public GaugeBuilder<T> tag(String key, String value) {
        builder.tag(key, value);
        return this;
    }

    public T register(MeterRegistry registry) {
        Meter.Id meterId = builder.register(registry).getId();
        gaugeSupplier.setId(meterId);
        return map.computeIfAbsent(meterId, id -> factory.get());
    }

    /**
     * Registers the gauge, if needed, and counts one more use of its id (the id after meter filters). Several
     * acquires that end up with the same id share one value. Give the use back with
     * {@link Gauges#release(Gauges.Lease)}: the gauge is removed from the registry when its last use is given back.
     */
    public Gauges.Lease<T> acquire(MeterRegistry registry) {
        if (gauges == null) {
            throw new IllegalStateException("Gauge builder not created by Gauges#builder");
        }
        return gauges.acquire(builder, gaugeSupplier, registry);
    }

    public T register(MeterRegistry registry, T externalValue) {
        Meter.Id meterId = builder.register(registry).getId();
        gaugeSupplier.setId(meterId);
        return map.computeIfAbsent(meterId, id -> externalValue);
    }
}

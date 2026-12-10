package io.quarkus.micrometer.runtime.meters;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class GaugesTest {

    @Test
    void longAdderFactoryCreatesWorkingGauge() {
        Gauges<LongAdder> gauges = Gauges.longAdder();
        MeterRegistry registry = new SimpleMeterRegistry();

        LongAdder adder = gauges.builder("test.longadder", LongAdder::doubleValue)
                .register(registry);
        adder.add(5);

        assertEquals(5.0, registry.get("test.longadder").gauge().value());
    }

    @Test
    void atomicIntegerFactoryCreatesWorkingGauge() {
        Gauges<AtomicInteger> gauges = Gauges.atomicInteger();
        MeterRegistry registry = new SimpleMeterRegistry();

        AtomicInteger value = gauges.builder("test.atomicint", AtomicInteger::doubleValue)
                .register(registry);
        value.set(7);

        assertEquals(7.0, registry.get("test.atomicint").gauge().value());
    }

    @Test
    void customFactoryCreatesWorkingGauge() {
        Gauges<double[]> gauges = Gauges.of(() -> new double[] { 0.0 });
        MeterRegistry registry = new SimpleMeterRegistry();

        double[] arr = gauges.builder("test.custom", a -> a[0])
                .register(registry);
        arr[0] = 3.14;

        assertEquals(3.14, registry.get("test.custom").gauge().value(), 0.001);
    }

    /**
     * Different gauges share one id when a user meter filter removes or rewrites the tag that tells them apart, for
     * example {@code MeterFilter.ignoreTags("address")} on the event-bus gauges. They then share one value, and the
     * gauge must stay until the last of them is released.
     */
    @Test
    void acquiredGaugesSharingAnIdThroughAFilterAreRemovedWithTheLastRelease() {
        Gauges<LongAdder> gauges = Gauges.longAdder();
        MeterRegistry registry = new SimpleMeterRegistry();
        registry.config().meterFilter(MeterFilter.ignoreTags("address"));

        Gauges.Lease<LongAdder> a = gauges.builder("test.shared", LongAdder::doubleValue).tag("address", "a")
                .acquire(registry);
        Gauges.Lease<LongAdder> b = gauges.builder("test.shared", LongAdder::doubleValue).tag("address", "b")
                .acquire(registry);
        assertSame(a.gaugeValue(), b.gaugeValue());
        a.gaugeValue().add(2);

        gauges.release(a);
        assertEquals(2.0, registry.get("test.shared").gauge().value());

        gauges.release(b);
        assertNull(registry.find("test.shared").gauge());
        assertTrue(gauges.isEmpty());
    }

    @Test
    void reacquiredGaugeStartsFromAFreshValueAndIgnoresStaleRelease() {
        Gauges<LongAdder> gauges = Gauges.longAdder();
        MeterRegistry registry = new SimpleMeterRegistry();

        Gauges.Lease<LongAdder> old = gauges.builder("test.again", LongAdder::doubleValue).acquire(registry);
        old.gaugeValue().add(5);
        gauges.release(old);

        Gauges.Lease<LongAdder> current = gauges.builder("test.again", LongAdder::doubleValue).acquire(registry);
        assertEquals(0.0, registry.get("test.again").gauge().value());

        // releasing the old lease again must not affect the new one
        gauges.release(old);
        current.gaugeValue().add(1);
        assertEquals(1.0, registry.get("test.again").gauge().value());
    }

    /**
     * A meter filter that denies the gauge (for example {@code denyNameStartsWith("eventBus")}) makes the registry
     * return a no-op gauge it doesn't keep, but {@code Gauges} still holds a value for it until the last release.
     */
    @Test
    void deniedGaugeStateIsDroppedOnRelease() {
        Gauges<LongAdder> gauges = Gauges.longAdder();
        MeterRegistry registry = new SimpleMeterRegistry();
        registry.config().meterFilter(MeterFilter.denyNameStartsWith("test.denied"));

        Gauges.Lease<LongAdder> lease = gauges.builder("test.denied", LongAdder::doubleValue).acquire(registry);
        assertNull(registry.find("test.denied").gauge());

        gauges.release(lease);
        assertTrue(gauges.isEmpty());
    }
}

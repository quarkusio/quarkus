package io.quarkus.micrometer.runtime.binder.vertx;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.jboss.logging.Logger;

import io.quarkus.micrometer.runtime.binder.HttpBinderConfiguration;
import io.quarkus.micrometer.runtime.binder.RequestMetricInfo;
import io.quarkus.micrometer.runtime.config.runtime.VertxEventBusConfig;

/**
 * Turns an event bus address into the value of the {@code address} tag, or {@code null} when the address is not
 * measured. Internal Vert.x addresses are never measured. The others go through the configured match patterns, then
 * the ignore patterns, then the limit on distinct values.
 * <p>
 * The configuration is set on each application start, before Vert.x is created or, in dev mode, reused, so it
 * already applies to handlers registered at startup. Setting it again starts the limit over.
 */
final class EventBusAddressNormalizer {
    private static final Logger log = Logger.getLogger(EventBusAddressNormalizer.class);

    private volatile State state;

    /**
     * Compiles the configuration and starts counting distinct addresses from zero.
     *
     * @throws java.util.regex.PatternSyntaxException if an ignore pattern is not a valid regular expression
     */
    void configure(VertxEventBusConfig config) {
        state = new State(config);
    }

    /**
     * @return the value of the {@code address} tag, or {@code null} if the address is not measured
     */
    String normalize(String address) {
        if (isInternal(address)) {
            return null;
        }
        State current = state;
        // Not configured: measure the address as is
        return current == null ? address : current.normalize(address);
    }

    private static boolean isInternal(String address) {
        return address.startsWith("__vertx.");
    }

    /**
     * The compiled configuration and the distinct values measured with it.
     */
    private static final class State {
        private final Map<Pattern, String> matchPatterns;
        private final List<Pattern> ignorePatterns;
        private final int maxAddressTags;

        private final ConcurrentMap<String, Boolean> addresses = new ConcurrentHashMap<>();
        private final AtomicInteger count = new AtomicInteger();
        private final AtomicBoolean warned = new AtomicBoolean();
        private final Function<String, Boolean> reserve = new Function<>() {
            @Override
            public Boolean apply(String address) {
                // Runs once per new address; returning null leaves the address out
                for (;;) {
                    int n = count.get();
                    if (n >= maxAddressTags) {
                        return null;
                    }
                    if (count.compareAndSet(n, n + 1)) {
                        return Boolean.TRUE;
                    }
                }
            }
        };

        State(VertxEventBusConfig config) {
            this.matchPatterns = HttpBinderConfiguration.getMatchPatterns(config.matchPatterns(), null);
            this.ignorePatterns = HttpBinderConfiguration.getIgnorePatterns(config.ignorePatterns(), null);
            this.maxAddressTags = config.maxAddressTags();
        }

        String normalize(String address) {
            String value = RequestMetricInfo.applyMatchPatterns(address, matchPatterns);
            value = RequestMetricInfo.filterIgnored(value, ignorePatterns);
            if (value == null) {
                return null;
            }
            if (addresses.get(value) != null || addresses.computeIfAbsent(value, reserve) != null) {
                return value;
            }
            if (warned.compareAndSet(false, true)) {
                log.warnf("Event bus metrics reached the maximum number of address tag values (%d): addresses "
                        + "not measured yet are no longer measured. Raise "
                        + "quarkus.micrometer.binder.vertx.event-bus.max-address-tags, or group addresses with "
                        + "quarkus.micrometer.binder.vertx.event-bus.match-patterns.", maxAddressTags);
            }
            return null;
        }
    }
}

package io.quarkus.micrometer.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.pause.ClockDriftPauseDetector;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * LatencyUtils is not on the classpath: the references to it are removed from {@code AbstractTimer}, timers work as usual,
 * and configuring a {@link ClockDriftPauseDetector} just disables pause detection, as Micrometer does without LatencyUtils.
 */
public class PauseDetectorWithoutLatencyUtilsTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .overrideConfigKey("quarkus.micrometer.binder-enabled-default", "false")
            .overrideConfigKey("quarkus.micrometer.registry-enabled-default", "false")
            .overrideConfigKey("quarkus.otel.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .setLogRecordPredicate(r -> r.getMessage() != null && r.getMessage().contains("LatencyUtils"))
            .assertLogRecords(records -> assertThat(records)
                    .anySatisfy(r -> assertThat(r.getMessage())
                            .contains("LatencyUtils is not on the runtime classpath. Pause detection is disabled.")));

    @Test
    public void testTimerWithClockDriftPauseDetector() throws Exception {
        assertThat(Thread.currentThread().getContextClassLoader()
                .getResource("org/LatencyUtils/IntervalEstimator.class"))
                .as("LatencyUtils should not be on the classpath for this test")
                .isNull();

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        registry.config().pauseDetector(new ClockDriftPauseDetector(Duration.ofMillis(10), Duration.ofMillis(10)));

        Timer timer = Timer.builder("test.timer").register(registry);
        timer.record(42, TimeUnit.MILLISECONDS);
        timer.record(() -> {
        });

        assertThat(timer.count()).isEqualTo(2);
        assertThat(timer.totalTime(TimeUnit.MILLISECONDS)).isGreaterThanOrEqualTo(42);

        registry.close();
    }
}

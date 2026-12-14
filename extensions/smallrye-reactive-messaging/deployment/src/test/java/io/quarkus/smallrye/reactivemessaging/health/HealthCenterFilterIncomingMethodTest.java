package io.quarkus.smallrye.reactivemessaging.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.eclipse.microprofile.reactive.messaging.Outgoing;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.Multi;
import io.smallrye.reactive.messaging.health.HealthReport;
import io.smallrye.reactive.messaging.providers.extension.HealthCenter;

/**
 * A failure that reaches an {@code @Incoming} method is reported as {@code application-<bean class>#<method>}, not under
 * the channel name. The {@code quarkus.messaging.health."<channel>".*} filter must still apply to it when it is
 * configured for the channel the method consumes, and the generated key must keep working.
 */
public class HealthCenterFilterIncomingMethodTest {

    static final String READINESS_ONLY = "application-" + ReadinessOnlyConsumer.class.getName() + "#consume";
    static final String GENERATED_KEY = "application-" + GeneratedKeyConsumer.class.getName() + "#consume";
    static final String NOT_FILTERED = "application-" + NotFilteredConsumer.class.getName() + "#consume";
    static final String ONE_OF_TWO_DISABLED = "application-" + OneOfTwoDisabledConsumer.class.getName() + "#consume";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(Sources.class, FilteredConsumer.class, ReadinessOnlyConsumer.class,
                            GeneratedKeyConsumer.class, NotFilteredConsumer.class, OneOfTwoDisabledConsumer.class,
                            BothDisabledConsumer.class))
            .overrideConfigKey("quarkus.http.test-port", "0")
            .overrideConfigKey("quarkus.messaging.health.\"my-channel\".enabled", "false")
            .overrideConfigKey("quarkus.messaging.health.\"readiness-only-channel\".readiness.enabled", "false")
            .overrideConfigKey("quarkus.messaging.health.\"" + GENERATED_KEY + "\".enabled", "false")
            .overrideConfigKey("quarkus.messaging.health.\"one-of-two-a\".enabled", "false")
            .overrideConfigKey("quarkus.messaging.health.\"both-a\".enabled", "false")
            .overrideConfigKey("quarkus.messaging.health.\"both-b\".enabled", "false");

    @Inject
    HealthCenter healthCenter;

    @Test
    public void filterAppliesToIncomingMethodFailures() {
        // the not filtered channel fails last, so the other failures have been reported by then
        await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(failures(healthCenter.getLiveness())).contains(NOT_FILTERED));

        // a method consuming two channels is filtered out only when both are disabled
        assertThat(failures(healthCenter.getReadiness())).containsExactlyInAnyOrder(NOT_FILTERED, ONE_OF_TWO_DISABLED);
        assertThat(failures(healthCenter.getLiveness())).containsExactlyInAnyOrder(NOT_FILTERED, READINESS_ONLY,
                ONE_OF_TWO_DISABLED);
    }

    private static List<String> failures(HealthReport report) {
        return report.getChannels().stream()
                .filter(info -> !info.isOk())
                .map(HealthReport.ChannelInfo::getChannel)
                .toList();
    }

    @ApplicationScoped
    public static class Sources {

        static final Duration FIRST = Duration.ofMillis(100);
        static final Duration LAST = Duration.ofMillis(1000);

        @Outgoing("my-channel")
        public Multi<String> myChannel() {
            return failing("my-channel", FIRST);
        }

        @Outgoing("readiness-only-channel")
        public Multi<String> readinessOnlyChannel() {
            return failing("readiness-only-channel", FIRST);
        }

        @Outgoing("generated-key-channel")
        public Multi<String> generatedKeyChannel() {
            return failing("generated-key-channel", FIRST);
        }

        @Outgoing("one-of-two-a")
        public Multi<String> oneOfTwoA() {
            return failing("one-of-two-a", FIRST);
        }

        @Outgoing("one-of-two-b")
        public Multi<String> oneOfTwoB() {
            return failing("one-of-two-b", FIRST);
        }

        @Outgoing("both-a")
        public Multi<String> bothA() {
            return failing("both-a", FIRST);
        }

        @Outgoing("both-b")
        public Multi<String> bothB() {
            return failing("both-b", FIRST);
        }

        @Outgoing("not-filtered-channel")
        public Multi<String> notFilteredChannel() {
            return failing("not-filtered-channel", LAST);
        }

        // fails after the subscription, like a consumer that is not authorized to read the topic
        private static Multi<String> failing(String channel, Duration delay) {
            return Multi.createFrom().ticks().startingAfter(delay).every(delay)
                    .onItem().failWith(tick -> new IllegalStateException("Not authorized to read " + channel))
                    .map(String::valueOf);
        }
    }

    @ApplicationScoped
    public static class FilteredConsumer {

        @Incoming("my-channel")
        public void consume(String payload) {
        }
    }

    @ApplicationScoped
    public static class ReadinessOnlyConsumer {

        @Incoming("readiness-only-channel")
        public void consume(String payload) {
        }
    }

    @ApplicationScoped
    public static class GeneratedKeyConsumer {

        @Incoming("generated-key-channel")
        public void consume(String payload) {
        }
    }

    @ApplicationScoped
    public static class NotFilteredConsumer {

        @Incoming("not-filtered-channel")
        public void consume(String payload) {
        }
    }

    @ApplicationScoped
    public static class OneOfTwoDisabledConsumer {

        @Incoming("one-of-two-a")
        @Incoming("one-of-two-b")
        public void consume(String payload) {
        }
    }

    @ApplicationScoped
    public static class BothDisabledConsumer {

        @Incoming("both-a")
        @Incoming("both-b")
        public void consume(String payload) {
        }
    }
}

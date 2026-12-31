package io.quarkus.redis.lettuce.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.TimeoutOptions;
import io.quarkus.redis.client.RedisClientName;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.lettuce.LettuceClientCustomizer;
import io.quarkus.redis.lettuce.runtime.internal.LettuceClientSetup;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.QuarkusTestResource;

/**
 * Verifies that the {@link LettuceClientCustomizer} beans are applied to every Lettuce client, after the configuration
 * and in priority order: they see the URI and the options the configuration produced and can change them.
 */
@QuarkusTestResource(RedisTestResource.class)
public class LettuceClientCustomizerTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(First.class, Second.class))
            .overrideConfigKey("quarkus.redis.hosts", "${quarkus.redis.tr}")
            .overrideConfigKey("quarkus.redis.configure-client-name", "true")
            .overrideConfigKey("quarkus.redis.client-name", "from-config")
            .overrideConfigKey("quarkus.redis.max-waiting-handlers", "512")
            .overrideConfigKey("quarkus.redis.other.hosts", "${quarkus.redis.tr}")
            // no RedisOptionsCustomizer bean: nothing to report
            .setLogRecordPredicate(record -> LettuceClientSetup.class.getName().equals(record.getLoggerName())
                    && record.getLevel().intValue() >= Level.WARNING.intValue())
            .assertLogRecords(records -> assertThat(records).isEmpty());

    @Inject
    RedisDataSource ds;

    @Inject
    RedisClient client;

    @Inject
    @RedisClientName("other")
    RedisDataSource other;

    @Inject
    @RedisClientName("other")
    RedisClient otherClient;

    @Test
    void theUriIsCustomizedAfterTheConfigurationInPriorityOrder() {
        // the configuration named the connection, the customizer with the highest priority ran first
        assertThat(ds.execute("CLIENT", "GETNAME").toString()).isEqualTo("from-config-first-second");
        // a client the configuration does not name
        assertThat(other.execute("CLIENT", "GETNAME").toString()).isEqualTo("other-first-second");
    }

    @Test
    void theOptionsAreCustomizedAfterTheConfiguration() {
        // max-waiting-handlers was applied before the customizer, which doubled it
        assertThat(First.QUEUE_SIZES).containsExactlyInAnyOrder("<default>=512", "other=2048");
        assertThat(client.getOptions().getRequestQueueSize()).isEqualTo(1024);
        assertThat(otherClient.getOptions().getRequestQueueSize()).isEqualTo(4096);
        assertThat(client.getOptions().isPingBeforeActivateConnection()).isFalse();
    }

    @Test
    void theCommandTimeoutStaysTheOneOfTheClient() {
        assertThat(client.getOptions().getTimeoutOptions().isTimeoutCommands())
                .as("the timeout options set by a customizer are replaced").isTrue();
    }

    @ApplicationScoped
    @Priority(10)
    public static class First implements LettuceClientCustomizer {

        static final List<String> QUEUE_SIZES = new CopyOnWriteArrayList<>();

        @Override
        public void customize(String clientName, RedisURI uri) {
            String configured = uri.getClientName();
            uri.setClientName((configured != null ? configured : clientName) + "-first");
        }

        @Override
        public void customize(String clientName, ClientOptions.Builder options) {
            int configured = options.build().getRequestQueueSize();
            QUEUE_SIZES.add(clientName + "=" + configured);
            options.requestQueueSize(configured * 2)
                    .pingBeforeActivateConnection(false)
                    .timeoutOptions(TimeoutOptions.builder().timeoutCommands(false).build());
        }
    }

    @ApplicationScoped
    @Priority(1)
    public static class Second implements LettuceClientCustomizer {

        @Override
        public void customize(String clientName, RedisURI uri) {
            uri.setClientName(uri.getClientName() + "-second");
        }
    }
}

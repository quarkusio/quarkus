package io.quarkus.redis.lettuce.deployment.sentinel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.lettuce.LettuceClientCustomizer;
import io.quarkus.redis.lettuce.deployment.RedisSentinelTestResource;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.QuarkusTestResource;

/**
 * A {@link LettuceClientCustomizer} on a Sentinel client: it is called for every sentinel, and the connection to the
 * master takes its settings from the first one.
 */
@QuarkusTestResource(RedisSentinelTestResource.class)
public class LettuceSentinelClientCustomizerTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(SentinelCustomizer.class))
            .overrideConfigKey("quarkus.redis.hosts", "${redis.sentinel.hosts}")
            .overrideConfigKey("quarkus.redis.client-type", "sentinel")
            .overrideConfigKey("quarkus.redis.master-name", "${redis.sentinel.master-name}");

    @Inject
    RedisDataSource ds;

    @Inject
    RedisClient client;

    @Test
    void everySentinelIsCustomized() {
        assertThat(SentinelCustomizer.URIS).hasSize(3);
        // the master is connected to with the settings of the first sentinel
        assertThat(ds.execute("CLIENT", "GETNAME").toString()).isEqualTo("named-by-customizer");
    }

    @Test
    void theOptionsAreCustomized() {
        assertThat(client.getOptions().isPingBeforeActivateConnection()).isFalse();
        assertThat(client.getOptions().getTimeoutOptions().isTimeoutCommands()).isTrue();
    }

    @ApplicationScoped
    public static class SentinelCustomizer implements LettuceClientCustomizer {

        static final List<String> URIS = new CopyOnWriteArrayList<>();

        @Override
        public void customize(String clientName, RedisURI uri) {
            URIS.add(uri.getHost() + ":" + uri.getPort());
            uri.setClientName("named-by-customizer");
        }

        @Override
        public void customize(String clientName, ClientOptions.Builder options) {
            options.pingBeforeActivateConnection(false);
        }
    }
}

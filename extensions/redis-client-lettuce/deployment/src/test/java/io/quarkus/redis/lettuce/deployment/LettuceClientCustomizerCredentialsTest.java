package io.quarkus.redis.lettuce.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.lettuce.core.CredentialsProvider;
import io.lettuce.core.RedisCredentials;
import io.lettuce.core.RedisURI;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.lettuce.LettuceClientCustomizer;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.QuarkusTestResource;

/**
 * Verifies that a {@link LettuceClientCustomizer} can supply the credentials: the server requires a password, the
 * configuration has none, and the credentials provider the customizer sets on the URI is asked for it when a
 * connection is opened.
 */
@QuarkusTestResource(RedisPasswordTestResource.class)
public class LettuceClientCustomizerCredentialsTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Credentials.class))
            .overrideConfigKey("quarkus.redis.hosts", "${redis.requirepass.uri}");

    @Inject
    RedisDataSource ds;

    @Test
    void theCredentialsProviderOfTheCustomizerIsUsed() {
        assertThat(ds.execute("PING").toString()).isEqualTo("PONG");
        ds.value(String.class).set("lettuce:customizer:key", "value");
        assertThat(ds.value(String.class).get("lettuce:customizer:key")).isEqualTo("value");
        assertThat(Credentials.RESOLVED).as("the credentials provider was asked for the credentials").hasPositiveValue();
    }

    @ApplicationScoped
    public static class Credentials implements LettuceClientCustomizer {

        static final AtomicInteger RESOLVED = new AtomicInteger();

        @Override
        public void customize(String clientName, RedisURI uri) {
            uri.setCredentialsProvider(CredentialsProvider.from(() -> {
                RESOLVED.incrementAndGet();
                return RedisCredentials.just(null, RedisPasswordTestResource.PASSWORD);
            }));
        }
    }
}

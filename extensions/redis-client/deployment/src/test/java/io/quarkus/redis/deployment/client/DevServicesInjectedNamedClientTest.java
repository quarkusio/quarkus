package io.quarkus.redis.deployment.client;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.redis.client.RedisClientName;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.runtime.client.config.RedisConfig;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Dev Services must start a container for a named client that is injected, even without any configuration, and none
 * for the default client that nothing uses.
 */
public class DevServicesInjectedNamedClientTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication();

    @Inject
    @RedisClientName("injected")
    RedisDataSource dataSource;

    @Inject
    RedisConfig redisConfig;

    @Test
    void devServicesConfigureInjectedNamedClient() {
        assertThat(redisConfig.clients().get("injected").hosts()).isPresent();
        assertThat(redisConfig.clients().get(RedisConfig.DEFAULT_CLIENT_NAME).hosts()).isEmpty();

        dataSource.value(String.class).set("key", "value");
        assertThat(dataSource.value(String.class).get("key")).isEqualTo("value");
    }
}

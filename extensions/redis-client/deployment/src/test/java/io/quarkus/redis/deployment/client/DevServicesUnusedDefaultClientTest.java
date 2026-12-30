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
 * Dev Services must not start a container for the default client when the application only uses named clients.
 */
public class DevServicesUnusedDefaultClientTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.redis.first.hosts", "redis://localhost:9999")
            .overrideConfigKey("quarkus.redis.second.hosts", "redis://localhost:9998");

    @Inject
    @RedisClientName("first")
    RedisDataSource first;

    @Inject
    @RedisClientName("second")
    RedisDataSource second;

    @Inject
    RedisConfig redisConfig;

    @Test
    void defaultClientIsNotConfiguredByDevServices() {
        assertThat(redisConfig.clients().get(RedisConfig.DEFAULT_CLIENT_NAME).hosts()).isEmpty();
        assertThat(redisConfig.clients().get("first").hosts()).isPresent();
        assertThat(redisConfig.clients().get("second").hosts()).isPresent();
    }
}

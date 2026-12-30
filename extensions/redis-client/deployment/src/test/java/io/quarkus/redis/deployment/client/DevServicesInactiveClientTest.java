package io.quarkus.redis.deployment.client;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.redis.runtime.client.config.RedisConfig;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Dev Services must not start a container for a client that is deactivated.
 */
public class DevServicesInactiveClientTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.redis.active", "false");

    @Inject
    RedisConfig redisConfig;

    @Test
    void inactiveClientIsNotConfiguredByDevServices() {
        // Dev Services set the hosts of the client, so it is empty there is no devservice
        assertThat(redisConfig.clients().get(RedisConfig.DEFAULT_CLIENT_NAME).hosts()).isEmpty();
    }
}

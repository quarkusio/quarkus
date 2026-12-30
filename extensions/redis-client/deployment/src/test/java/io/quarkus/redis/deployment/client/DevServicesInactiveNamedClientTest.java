package io.quarkus.redis.deployment.client;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.redis.runtime.client.config.RedisConfig;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Dev Services must not start a container for a named client that is deactivated, whether its name is set with or
 * without quotes.
 */
public class DevServicesInactiveNamedClientTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.\"quoted\".devservices.enabled", "true")
            .overrideConfigKey("quarkus.redis.\"quoted\".active", "false")
            .overrideConfigKey("quarkus.redis.unquoted.devservices.enabled", "true")
            .overrideConfigKey("quarkus.redis.unquoted.active", "false");

    @Inject
    RedisConfig redisConfig;

    @Test
    void inactiveNamedClientsAreNotConfiguredByDevServices() {
        // Dev Services set the hosts of the client, so it is empty there is no devservice
        assertThat(redisConfig.clients().get("quoted").hosts()).isEmpty();
        assertThat(redisConfig.clients().get("unquoted").hosts()).isEmpty();
    }
}

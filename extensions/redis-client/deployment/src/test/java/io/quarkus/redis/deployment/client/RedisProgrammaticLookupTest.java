package io.quarkus.redis.deployment.client;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.redis.client.RedisClientName;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * A programmatic lookup only finds the clients that are defined: the runtime configuration is not read to discover
 * more clients.
 */
public class RedisProgrammaticLookupTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.injected.hosts", "redis://localhost:9999")
            .overrideConfigKey("quarkus.redis.configured.hosts", "redis://localhost:9999")
            .overrideConfigKey("quarkus.redis.configured.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.hosts-only.hosts", "redis://localhost:9999");

    @Inject
    @Any
    Instance<RedisDataSource> dataSources;

    @Inject
    @RedisClientName("injected")
    Instance<RedisDataSource> injected;

    @Test
    void lookupFindsDefinedClients() {
        assertThat(injected.isResolvable()).isTrue();
        assertThat(dataSources.select(RedisClientName.Literal.of("injected")).isResolvable()).isTrue();
        // a build time property defines the client
        assertThat(dataSources.select(RedisClientName.Literal.of("configured")).isResolvable()).isTrue();
    }

    @Test
    void lookupDoesNotFindClientWithHostsOnly() {
        assertThat(dataSources.select(RedisClientName.Literal.of("hosts-only")).isUnsatisfied()).isTrue();
    }
}

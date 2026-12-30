package io.quarkus.redis.deployment.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.Collection;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.redis.client.RedisHostsProvider;
import io.quarkus.redis.runtime.client.config.RedisConfig;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.common.annotation.Identifier;

/**
 * Dev Services must not start a container for a client that gets its hosts from a hosts provider.
 */
public class DevServicesHostsProviderClientTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(MyHostsProvider.class))
            .overrideConfigKey("quarkus.redis.hosts-provider-name", "my-hosts-provider");

    @Inject
    RedisConfig redisConfig;

    @Test
    void clientWithHostsProviderIsNotConfiguredByDevServices() {
        // Dev Services set the hosts of the client they start a container for
        assertThat(redisConfig.clients().get(RedisConfig.DEFAULT_CLIENT_NAME).hosts()).isEmpty();
    }

    @ApplicationScoped
    @Identifier("my-hosts-provider")
    public static class MyHostsProvider implements RedisHostsProvider {

        @Override
        public Collection<URI> getHosts() {
            return List.of(URI.create("redis://localhost:9999"));
        }
    }
}

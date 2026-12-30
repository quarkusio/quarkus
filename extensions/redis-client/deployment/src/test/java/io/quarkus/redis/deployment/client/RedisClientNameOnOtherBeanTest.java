package io.quarkus.redis.deployment.client;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.arc.Arc;
import io.quarkus.redis.client.RedisClientName;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.mutiny.redis.client.Redis;

/**
 * A {@link RedisClientName} that is not on an injection point of a Redis client or data source does not define a
 * Redis client.
 */
public class RedisClientNameOnOtherBeanTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Names.class))
            .overrideConfigKey("quarkus.devservices.enabled", "false");

    @Inject
    @RedisClientName("other")
    String name;

    @Test
    public void qualifierOnOtherBeanDoesNotDefineClient() {
        assertThat(name).isEqualTo("other-name");

        RedisClientName other = RedisClientName.Literal.of("other");
        assertThat(Arc.container().select(Redis.class, other).isUnsatisfied()).isTrue();
        assertThat(Arc.container().select(RedisDataSource.class, other).isUnsatisfied()).isTrue();
    }

    @ApplicationScoped
    public static class Names {

        @Produces
        @RedisClientName("other")
        String name() {
            return "other-name";
        }
    }
}

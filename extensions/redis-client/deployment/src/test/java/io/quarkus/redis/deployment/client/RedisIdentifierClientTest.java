package io.quarkus.redis.deployment.client;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.arc.Arc;
import io.quarkus.redis.client.RedisClientName;
import io.quarkus.redis.datasource.ReactiveRedisDataSource;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.common.annotation.Identifier;
import io.vertx.mutiny.redis.client.Redis;

/**
 * A named client can be injected with {@link Identifier} alone, without any {@link RedisClientName} in the
 * application.
 */
public class RedisIdentifierClientTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.identified.hosts", "redis://localhost:9999");

    @Inject
    @Identifier("identified")
    Redis client;

    @Inject
    @Identifier("identified")
    RedisDataSource dataSource;

    @Inject
    @Identifier("identified")
    ReactiveRedisDataSource reactiveDataSource;

    @Test
    void identifierSelectsTheNamedClient() {
        assertThat(client).isNotNull();
        assertThat(dataSource).isNotNull();
        assertThat(reactiveDataSource).isNotNull();
    }

    @Test
    void bothQualifiersSelectTheSameBean() {
        assertThat(Arc.container().select(Redis.class, RedisClientName.Literal.of("identified")).getHandle().getBean())
                .isSameAs(Arc.container().select(Redis.class, Identifier.Literal.of("identified")).getHandle().getBean());
        assertThat(Arc.container().select(RedisDataSource.class, RedisClientName.Literal.of("identified")).getHandle()
                .getBean())
                .isSameAs(Arc.container().select(RedisDataSource.class, Identifier.Literal.of("identified")).getHandle()
                        .getBean());
    }
}

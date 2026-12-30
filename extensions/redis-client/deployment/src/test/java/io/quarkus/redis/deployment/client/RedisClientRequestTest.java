package io.quarkus.redis.deployment.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.arc.Arc;
import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.redis.client.RedisClientName;
import io.quarkus.redis.datasource.ReactiveRedisDataSource;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.deployment.spi.RedisClientRequestBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.mutiny.redis.client.Redis;

/**
 * An extension can request a client, so its beans are registered when there are no injection points. The clients
 * that are not requested are not registered.
 */
public class RedisClientRequestTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.hosts", "redis://localhost:9999")
            .overrideConfigKey("quarkus.redis.second.hosts", "redis://localhost:9999")
            .overrideConfigKey("quarkus.redis.third.hosts", "redis://localhost:9999")
            .addBuildChainCustomizer(buildCustomizer());

    @Test
    public void requestedClientsAreRegistered() {
        assertThat(Arc.container().select(Redis.class).isResolvable()).isTrue();
        assertThat(Arc.container().select(RedisDataSource.class).isResolvable()).isTrue();

        RedisClientName second = RedisClientName.Literal.of("second");
        assertThat(Arc.container().select(Redis.class, second).isResolvable()).isTrue();
        assertThat(Arc.container().select(ReactiveRedisDataSource.class, second).isResolvable()).isTrue();
    }

    @Test
    public void otherClientsAreNotRegistered() {
        RedisClientName third = RedisClientName.Literal.of("third");
        assertThat(Arc.container().select(Redis.class, third).isUnsatisfied()).isTrue();
        assertThat(Arc.container().select(RedisDataSource.class, third).isUnsatisfied()).isTrue();
    }

    private static Consumer<BuildChainBuilder> buildCustomizer() {
        return new Consumer<BuildChainBuilder>() {
            // This represents the extension.
            @Override
            public void accept(BuildChainBuilder builder) {
                builder.addBuildStep(context -> context.produce(List.of(
                        new RedisClientRequestBuildItem("<default>", "Test extension"),
                        new RedisClientRequestBuildItem("second", "Test extension"),
                        new RedisClientRequestBuildItem("second", "Another test extension"))))
                        .produces(RedisClientRequestBuildItem.class)
                        .build();
            }
        };
    }
}

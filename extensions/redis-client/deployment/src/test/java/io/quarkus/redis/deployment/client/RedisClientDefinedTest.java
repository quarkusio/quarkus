package io.quarkus.redis.deployment.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.Consumer;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.arc.Arc;
import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.deployment.builditem.RunTimeConfigurationDefaultBuildItem;
import io.quarkus.redis.client.RedisClientName;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.deployment.spi.RedisClientDefinedBuildItem;
import io.quarkus.redis.deployment.spi.RedisClientRequestBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.config.Config;

/**
 * Only the clients that are injected, requested by an extension or configured at build time are defined. The default
 * client is not defined when nothing uses it.
 */
public class RedisClientDefinedTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.injected.hosts", "redis://localhost:9999")
            .overrideConfigKey("quarkus.redis.requested.hosts", "redis://localhost:9999")
            .overrideConfigKey("quarkus.redis.configured.hosts", "redis://localhost:9999")
            .overrideConfigKey("quarkus.redis.configured.load-script", "no-file")
            .addBuildChainCustomizer(buildCustomizer());

    @Inject
    @RedisClientName("injected")
    RedisDataSource injected;

    @Test
    public void onlyUsedClientsAreDefined() {
        // set by the build step that consumes the defined clients
        assertThat(Config.get().getValues("test.redis.defined", String.class, String.class).keySet())
                .containsOnly("injected", "requested", "configured");
    }

    @Test
    public void configuredClientHasBeans() {
        assertThat(Arc.container().select(RedisDataSource.class, RedisClientName.Literal.of("configured")).isResolvable())
                .isTrue();
        assertThat(Arc.container().select(RedisDataSource.class).isUnsatisfied()).isTrue();
    }

    private static Consumer<BuildChainBuilder> buildCustomizer() {
        return new Consumer<BuildChainBuilder>() {
            // This represents the extension.
            @Override
            public void accept(BuildChainBuilder builder) {
                builder.addBuildStep(context -> context.produce(
                        new RedisClientRequestBuildItem("requested", "Test extension")))
                        .produces(RedisClientRequestBuildItem.class)
                        .build();
                builder.addBuildStep(context -> {
                    for (RedisClientDefinedBuildItem client : context.consumeMulti(RedisClientDefinedBuildItem.class)) {
                        context.produce(new RunTimeConfigurationDefaultBuildItem(
                                "test.redis.defined." + client.getName(), "true"));
                    }
                })
                        .consumes(RedisClientDefinedBuildItem.class)
                        .produces(RunTimeConfigurationDefaultBuildItem.class)
                        .build();
            }
        };
    }
}

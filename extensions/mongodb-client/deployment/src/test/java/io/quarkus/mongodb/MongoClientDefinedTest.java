package io.quarkus.mongodb;

import static io.quarkus.runtime.util.ProgrammingParadigm.BLOCKING;
import static io.quarkus.runtime.util.ProgrammingParadigm.REACTIVE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.TreeSet;
import java.util.function.Consumer;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.mongodb.client.MongoClient;

import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.deployment.builditem.RunTimeConfigurationDefaultBuildItem;
import io.quarkus.mongodb.deployment.spi.MongoClientDefinedBuildItem;
import io.quarkus.mongodb.deployment.spi.MongoClientRequestBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.config.Config;

/**
 * Only the clients that are injected or requested by an extension are defined. The default client is not defined
 * when nothing uses it.
 */
public class MongoClientDefinedTest {
    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.devservices.enabled", "false")
            .overrideConfigKey("quarkus.mongodb.injected.connection-string", "mongodb://localhost:9999")
            .overrideConfigKey("quarkus.mongodb.requested.connection-string", "mongodb://localhost:9999")
            .addBuildChainCustomizer(buildCustomizer());

    @Inject
    @MongoClientName("injected")
    MongoClient injected;

    @Test
    public void onlyUsedClientsAreDefined() {
        // set by the build step that consumes the defined clients
        assertThat(Config.get().getValues("test.mongodb.defined", String.class, String.class)).containsOnly(
                Map.entry("injected", BLOCKING.name()),
                Map.entry("requested", REACTIVE.name()));
    }

    private static Consumer<BuildChainBuilder> buildCustomizer() {
        return new Consumer<BuildChainBuilder>() {
            // This represents the extension.
            @Override
            public void accept(BuildChainBuilder builder) {
                builder.addBuildStep(context -> context.produce(
                        new MongoClientRequestBuildItem("requested", REACTIVE, "Test extension")))
                        .produces(MongoClientRequestBuildItem.class)
                        .build();
                builder.addBuildStep(context -> {
                    for (MongoClientDefinedBuildItem client : context.consumeMulti(MongoClientDefinedBuildItem.class)) {
                        context.produce(new RunTimeConfigurationDefaultBuildItem(
                                "test.mongodb.defined." + client.getName(),
                                String.join(",", new TreeSet<>(client.getParadigms()).stream().map(Enum::name).toList())));
                    }
                })
                        .consumes(MongoClientDefinedBuildItem.class)
                        .produces(RunTimeConfigurationDefaultBuildItem.class)
                        .build();
            }
        };
    }
}

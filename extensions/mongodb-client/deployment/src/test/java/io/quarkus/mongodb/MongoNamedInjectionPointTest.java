package io.quarkus.mongodb;

import static io.quarkus.runtime.util.ProgrammingParadigm.REACTIVE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.Consumer;

import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.mongodb.client.MongoClient;

import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.mongodb.deployment.spi.MongoClientRequestBuildItem;
import io.quarkus.mongodb.reactive.ReactiveMongoClient;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * {@code @Named} is not specific to MongoDB clients, so a {@code @Named} injection point only registers a client
 * that is known from a request, from build time configuration or from an injection point with a MongoDB qualifier.
 */
public class MongoNamedInjectionPointTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.devservices.enabled", "false")
            .overrideConfigKey("quarkus.mongodb.requested.connection-string", "mongodb://localhost:9999")
            .overrideConfigKey("quarkus.mongodb.injected.connection-string", "mongodb://localhost:9999")
            .overrideConfigKey("quarkus.mongodb.configured.connection-string", "mongodb://localhost:9999")
            .overrideConfigKey("quarkus.mongodb.configured.devservices.enabled", "false")
            .addBuildChainCustomizer(buildCustomizer());

    @Inject
    @Named("requested")
    Instance<MongoClient> requested;

    @Inject
    @MongoClientName("injected")
    ReactiveMongoClient injectedReactive;

    @Inject
    @Named("injected")
    Instance<MongoClient> injected;

    @Inject
    @Named("configured")
    Instance<MongoClient> configured;

    @Inject
    @Named("unknown")
    Instance<MongoClient> unknown;

    @Test
    public void namedInjectionPointsRegisterKnownClientsOnly() {
        assertThat(requested.isResolvable()).isTrue();
        assertThat(injected.isResolvable()).isTrue();
        assertThat(configured.isResolvable()).isTrue();
        assertThat(unknown.isUnsatisfied()).isTrue();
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
            }
        };
    }
}

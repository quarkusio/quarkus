package io.quarkus.mongodb;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.internal.MongoClientImpl;

import io.quarkus.arc.Arc;
import io.quarkus.arc.ClientProxy;
import io.quarkus.mongodb.reactive.ReactiveMongoClient;
import io.quarkus.mongodb.runtime.MongoClientCustomizer;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.common.annotation.Identifier;

/**
 * A named client can be injected and customized with {@link Identifier} alone, without any {@link MongoClientName}
 * in the application.
 */
public class MongoIdentifierClientTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(IdentifiedCustomizer.class))
            .overrideConfigKey("quarkus.devservices.enabled", "false")
            .overrideConfigKey("quarkus.mongodb.identified.connection-string", "mongodb://localhost:9999");

    @Inject
    @Identifier("identified")
    MongoClient client;

    @Inject
    @Identifier("identified")
    ReactiveMongoClient reactiveClient;

    @Test
    void identifierSelectsTheNamedClient() {
        MongoClientImpl clientImpl = (MongoClientImpl) ClientProxy.unwrap(client);
        assertThat(clientImpl.getSettings().getApplicationName()).isEqualTo("identified-app");
        assertThat(reactiveClient).isNotNull();
    }

    @Test
    void bothQualifiersSelectTheSameBean() {
        assertThat(Arc.container().select(MongoClient.class, MongoClientName.Literal.of("identified")).getHandle().getBean())
                .isSameAs(Arc.container().select(MongoClient.class, Identifier.Literal.of("identified")).getHandle()
                        .getBean());
    }

    @ApplicationScoped
    @Identifier("identified")
    public static class IdentifiedCustomizer implements MongoClientCustomizer {

        @Override
        public MongoClientSettings.Builder customize(MongoClientSettings.Builder builder) {
            return builder.applicationName("identified-app");
        }
    }
}

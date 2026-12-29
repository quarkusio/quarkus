package io.quarkus.mongodb;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.mongodb.reactive.ReactiveMongoClient;
import io.quarkus.mongodb.runtime.MongoConfig;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Dev Services must not start a container for the default client when the application only uses named clients.
 */
public class DevServicesUnusedDefaultClientTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.mongodb.first.connection-string", "mongodb://localhost:9999/first")
            .overrideConfigKey("quarkus.mongodb.second.connection-string", "mongodb://localhost:9999/second");

    @Inject
    @MongoClientName("first")
    ReactiveMongoClient first;

    @Inject
    @MongoClientName("second")
    ReactiveMongoClient second;

    @Inject
    MongoConfig mongoConfig;

    @Test
    void defaultClientIsNotConfiguredByDevServices() {
        assertThat(mongoConfig.clients().get(MongoConfig.DEFAULT_CLIENT_NAME).connectionString()).isEmpty();
        assertThat(mongoConfig.clients().get("first").connectionString()).hasValue("mongodb://localhost:9999/first");
        assertThat(mongoConfig.clients().get("second").connectionString()).hasValue("mongodb://localhost:9999/second");
    }
}

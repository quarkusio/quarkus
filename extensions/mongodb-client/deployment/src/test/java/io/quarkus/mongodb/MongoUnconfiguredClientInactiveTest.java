package io.quarkus.mongodb;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.mongodb.client.MongoClient;

import io.quarkus.arc.InjectableInstance;
import io.quarkus.mongodb.reactive.ReactiveMongoClient;
import io.quarkus.mongodb.runtime.MongoConfig;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * A client without hosts or connection string has no default address to connect to, so it is inactive.
 */
public class MongoUnconfiguredClientInactiveTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.mongodb.devservices.enabled", "false");

    @Inject
    InjectableInstance<MongoClient> mongoClient;

    @Inject
    InjectableInstance<ReactiveMongoClient> reactiveMongoClient;

    @Inject
    MongoConfig mongoConfig;

    @Test
    void unconfiguredClientIsInactive() {
        assertThat(mongoConfig.clients().get(MongoConfig.DEFAULT_CLIENT_NAME).hosts()).isEmpty();
        assertThat(mongoClient.listActive()).isEmpty();
        assertThat(reactiveMongoClient.listActive()).isEmpty();
    }
}

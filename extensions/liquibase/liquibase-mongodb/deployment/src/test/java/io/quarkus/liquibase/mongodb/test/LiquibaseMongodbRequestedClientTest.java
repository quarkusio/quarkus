package io.quarkus.liquibase.mongodb.test;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.mongodb.client.MongoClient;

import io.quarkus.arc.Arc;
import io.quarkus.mongodb.MongoClientName;
import io.quarkus.mongodb.reactive.ReactiveMongoClient;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Liquibase configured for a MongoDB client requests the blocking client, so the client exists even when the
 * application does not inject it. A client without Liquibase configuration is not requested.
 */
public class LiquibaseMongodbRequestedClientTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.devservices.enabled", "false")
            .overrideConfigKey("quarkus.liquibase-mongodb.inventory.change-log", "db/inventory.xml")
            .overrideConfigKey("quarkus.mongodb.inventory.connection-string", "mongodb://localhost:9999/inventory");

    @Test
    void liquibaseConfigurationRequestsTheBlockingClient() {
        MongoClientName inventory = MongoClientName.Literal.of("inventory");
        assertTrue(Arc.container().select(MongoClient.class, inventory).isResolvable());
        assertTrue(Arc.container().select(ReactiveMongoClient.class, inventory).isUnsatisfied());
    }

    @Test
    void clientWithoutLiquibaseConfigurationIsNotRequested() {
        assertTrue(Arc.container().select(MongoClient.class).isUnsatisfied());
        assertTrue(Arc.container().select(ReactiveMongoClient.class).isUnsatisfied());
    }
}

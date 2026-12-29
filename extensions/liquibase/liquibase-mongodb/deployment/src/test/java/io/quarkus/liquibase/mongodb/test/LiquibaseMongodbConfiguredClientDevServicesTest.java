package io.quarkus.liquibase.mongodb.test;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;

import io.quarkus.mongodb.MongoClientName;
import io.quarkus.mongodb.runtime.MongoConfig;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Liquibase configured for the default MongoDB client requests that client, so Dev Services start a container for it
 * even when the application only injects named clients.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "Dev Services require Docker, which is not available on Windows CI")
public class LiquibaseMongodbConfiguredClientDevServicesTest {

    private static final String CHANGE_LOG = """
            <databaseChangeLog
                    xmlns="http://www.liquibase.org/xml/ns/dbchangelog"
                    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                    xmlns:ext="http://www.liquibase.org/xml/ns/dbchangelog-ext"
                    xsi:schemaLocation="http://www.liquibase.org/xml/ns/dbchangelog https://www.liquibase.org/xml/ns/dbchangelog/dbchangelog-latest.xsd
                    http://www.liquibase.org/xml/ns/dbchangelog-ext https://www.liquibase.org/xml/ns/dbchangelog/dbchangelog-ext.xsd">
                <changeSet id="1" author="quarkus">
                    <ext:createCollection collectionName="Fruit"/>
                </changeSet>
            </databaseChangeLog>
            """;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addAsResource(new StringAsset(CHANGE_LOG), "db/changeLog.xml"))
            .overrideConfigKey("quarkus.liquibase-mongodb.change-log", "db/changeLog.xml")
            .overrideConfigKey("quarkus.liquibase-mongodb.migrate-at-start", "true")
            .overrideConfigKey("quarkus.mongodb.database", "fruits")
            .overrideConfigKey("quarkus.mongodb.other.connection-string", "mongodb://localhost:9999/other");

    @Inject
    @MongoClientName("other")
    MongoClient other;

    @Inject
    MongoConfig mongoConfig;

    @Test
    void liquibaseMigratesTheDefaultClientStartedByDevServices() {
        String connectionString = mongoConfig.clients().get(MongoConfig.DEFAULT_CLIENT_NAME).connectionString()
                .orElse(null);
        assertTrue(connectionString != null, "Dev Services did not configure the default client");

        try (MongoClient client = MongoClients.create(connectionString)) {
            List<String> collections = client.getDatabase("fruits").listCollectionNames().into(new ArrayList<>());
            assertTrue(collections.contains("Fruit"), "Collections: " + collections);
        }
    }
}

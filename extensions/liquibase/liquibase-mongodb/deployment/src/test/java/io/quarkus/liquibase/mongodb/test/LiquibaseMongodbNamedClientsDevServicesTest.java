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

import io.quarkus.mongodb.runtime.MongoConfig;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Liquibase configured for named MongoDB clients requests those clients, so Dev Services start a container for each
 * of them and the migrations run, even when the application does not inject the clients.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "Dev Services require Docker, which is not available on Windows CI")
public class LiquibaseMongodbNamedClientsDevServicesTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addAsResource(new StringAsset(changeLog("Fruit")), "db/first.xml")
                    .addAsResource(new StringAsset(changeLog("Vegetable")), "db/second.xml"))
            .overrideConfigKey("quarkus.mongodb.first.database", "fruits")
            .overrideConfigKey("quarkus.mongodb.second.database", "vegetables")
            .overrideConfigKey("quarkus.liquibase-mongodb.first.change-log", "db/first.xml")
            .overrideConfigKey("quarkus.liquibase-mongodb.first.migrate-at-start", "true")
            .overrideConfigKey("quarkus.liquibase-mongodb.second.change-log", "db/second.xml")
            .overrideConfigKey("quarkus.liquibase-mongodb.second.migrate-at-start", "true");

    @Inject
    MongoConfig mongoConfig;

    @Test
    void liquibaseMigratesTheNamedClientsStartedByDevServices() {
        assertTrue(collections("first", "fruits").contains("Fruit"));
        assertTrue(collections("second", "vegetables").contains("Vegetable"));
        assertTrue(mongoConfig.clients().get(MongoConfig.DEFAULT_CLIENT_NAME).connectionString().isEmpty(),
                "Dev Services configured the default client, which is not used");
    }

    private List<String> collections(String clientName, String database) {
        String connectionString = mongoConfig.clients().get(clientName).connectionString().orElse(null);
        assertTrue(connectionString != null, "Dev Services did not configure the client " + clientName);
        try (MongoClient client = MongoClients.create(connectionString)) {
            return client.getDatabase(database).listCollectionNames().into(new ArrayList<>());
        }
    }

    private static String changeLog(String collection) {
        return """
                <databaseChangeLog
                        xmlns="http://www.liquibase.org/xml/ns/dbchangelog"
                        xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                        xmlns:ext="http://www.liquibase.org/xml/ns/dbchangelog-ext"
                        xsi:schemaLocation="http://www.liquibase.org/xml/ns/dbchangelog https://www.liquibase.org/xml/ns/dbchangelog/dbchangelog-latest.xsd
                        http://www.liquibase.org/xml/ns/dbchangelog-ext https://www.liquibase.org/xml/ns/dbchangelog/dbchangelog-ext.xsd">
                    <changeSet id="1" author="quarkus">
                        <ext:createCollection collectionName="%s"/>
                    </changeSet>
                </databaseChangeLog>
                """
                .formatted(collection);
    }
}

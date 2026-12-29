package io.quarkus.liquibase.mongodb.test;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.arc.Arc;
import io.quarkus.arc.InjectableBean;
import io.quarkus.liquibase.mongodb.LiquibaseMongodbFactory;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Liquibase is inactive when the MongoDB client it uses has neither hosts nor a connection string, so the migration
 * at start is skipped instead of failing the application start.
 */
public class LiquibaseMongodbClientWithoutAddressTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.liquibase-mongodb.migrate-at-start", "true")
            .overrideConfigKey("quarkus.mongodb.devservices.enabled", "false");

    @Test
    void liquibaseIsInactiveWhenItsMongoClientHasNoAddress() {
        InjectableBean<LiquibaseMongodbFactory> liquibase = Arc.container().select(LiquibaseMongodbFactory.class)
                .getHandle().getBean();
        assertFalse(liquibase.isActive(), "Liquibase is active for a client without hosts and connection string");
    }
}

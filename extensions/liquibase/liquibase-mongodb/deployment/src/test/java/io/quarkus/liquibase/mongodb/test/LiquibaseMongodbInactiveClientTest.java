package io.quarkus.liquibase.mongodb.test;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.arc.Arc;
import io.quarkus.arc.InjectableBean;
import io.quarkus.liquibase.mongodb.LiquibaseMongodbFactory;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Liquibase is inactive when the MongoDB client it uses is deactivated, so the migration at start is skipped instead
 * of failing the application start.
 */
public class LiquibaseMongodbInactiveClientTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.liquibase-mongodb.migrate-at-start", "true")
            .overrideConfigKey("quarkus.mongodb.active", "false");

    @Test
    void liquibaseIsInactiveWhenItsMongoClientIsDeactivated() {
        InjectableBean<LiquibaseMongodbFactory> liquibase = Arc.container().select(LiquibaseMongodbFactory.class)
                .getHandle().getBean();
        assertFalse(liquibase.isActive(), "Liquibase is active for a deactivated client");
    }
}

package io.quarkus.flyway.test;

import static io.quarkus.datasource.common.runtime.DataSourceUtil.DEFAULT_DATASOURCE_NAME;
import static org.junit.jupiter.api.Assertions.assertFalse;

import jakarta.inject.Inject;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

public class FlywayExtensionConfigDefaultDataSourceTest {

    @Inject
    Flyway flyway;

    @Inject
    FlywayExtensionConfigFixture fixture;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClass(FlywayExtensionConfigFixture.class)
                    .addClasses(FlywayExtensionCallback.class, FlywayExtensionCallback2.class)
                    .addAsResource("config-for-default-datasource.properties", "application.properties"));

    @Test
    @DisplayName("Reads flyway configuration for default datasource correctly")
    public void testFlywayConfigInjection() {
        fixture.assertAllConfigurationSettings(flyway.getConfiguration(), DEFAULT_DATASOURCE_NAME);
        assertFalse(fixture.migrateAtStart(DEFAULT_DATASOURCE_NAME));
    }
}

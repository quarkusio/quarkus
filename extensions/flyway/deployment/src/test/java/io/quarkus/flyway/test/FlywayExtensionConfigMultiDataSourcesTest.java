package io.quarkus.flyway.test;

import static io.quarkus.datasource.common.runtime.DataSourceUtil.DEFAULT_DATASOURCE_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;

import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.agroal.runtime.AgroalDataSourceUtil;
import io.quarkus.flyway.FlywayDataSource;
import io.quarkus.flyway.runtime.FlywayContainerUtil;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Test a full configuration with default and two named datasources plus their flyway settings.
 */
public class FlywayExtensionConfigMultiDataSourcesTest {

    @Inject
    FlywayExtensionConfigFixture fixture;

    @Inject
    Flyway flyway;

    @Inject
    @FlywayDataSource("users")
    Flyway flywayUsers;

    @Inject
    @FlywayDataSource("inventory")
    Flyway flywayInventory;

    @Inject
    @Named("flyway_inventory")
    Flyway flywayNamedInventory;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(FlywayExtensionConfigFixture.class, FlywayExtensionCallback.class)
                    .addAsResource("config-for-multiple-datasources.properties", "application.properties"));

    @Test
    @DisplayName("Reads default flyway configuration for default datasource correctly")
    public void testFlywayDefaultConfigInjection() {
        fixture.assertAllConfigurationSettings(flyway.getConfiguration(), DEFAULT_DATASOURCE_NAME);
        assertFalse(fixture.migrateAtStart(DEFAULT_DATASOURCE_NAME));
    }

    @Test
    @DisplayName("Reads flyway configuration for datasource named 'users' correctly")
    public void testFlywayConfigNamedUsersInjection() {
        fixture.assertAllConfigurationSettings(flywayUsers.getConfiguration(), "users");
        assertFalse(fixture.migrateAtStart(DEFAULT_DATASOURCE_NAME));
    }

    @Test
    @DisplayName("Reads flyway configuration for datasource named 'inventory' correctly")
    public void testFlywayConfigNamedInventoryInjection() {
        fixture.assertAllConfigurationSettings(flywayInventory.getConfiguration(), "inventory");
        assertFalse(fixture.migrateAtStart(DEFAULT_DATASOURCE_NAME));
    }

    @Test
    @DisplayName("Reads flyway configuration directly named 'inventory_flyway' correctly")
    public void testFlywayConfigDirectlyNamedInventoryInjection() {
        fixture.assertAllConfigurationSettings(flywayNamedInventory.getConfiguration(), "inventory");
        assertFalse(fixture.migrateAtStart(DEFAULT_DATASOURCE_NAME));
    }

    @Test
    @DisplayName("Enumerates all active datasources, not just the default one")
    public void testActiveDataSourceNamesEnumeratesAllDatasources() {
        assertThat(AgroalDataSourceUtil.activeDataSourceNames())
                .containsExactlyInAnyOrder("<default>", "users", "inventory");
    }

    @Test
    @DisplayName("Enumerates all active Flyway containers, not just the default one")
    public void testActiveFlywayContainersEnumeratesAllDatasources() {
        assertThat(FlywayContainerUtil.getActiveFlywayContainers()).hasSize(3);
    }
}

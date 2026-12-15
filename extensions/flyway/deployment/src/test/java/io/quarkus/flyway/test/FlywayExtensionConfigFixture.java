package io.quarkus.flyway.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.configuration.FluentConfiguration;

import io.quarkus.flyway.runtime.FlywayBuildTimeConfig;
import io.quarkus.flyway.runtime.FlywayDataSourceBuildTimeConfig;
import io.quarkus.flyway.runtime.FlywayDataSourceRuntimeConfig;
import io.quarkus.flyway.runtime.FlywayRuntimeConfig;

/**
 * This fixture provides access to read the expected and the actual configuration of flyway.
 * It also provides a method combining all assertions to be reused for multiple tests.
 */
@ApplicationScoped
public class FlywayExtensionConfigFixture {

    @Inject
    FlywayBuildTimeConfig buildTimeConfig;
    @Inject
    FlywayRuntimeConfig runtimeConfig;

    public void assertAllConfigurationSettings(Configuration configuration, String dataSourceName) {
        FlywayDataSourceBuildTimeConfig expectedBuildTime = buildTimeConfig.datasources().get(dataSourceName);
        FlywayDataSourceRuntimeConfig expected = runtimeConfig.datasources().get(dataSourceName);

        assertThat(locations(configuration)).isEqualTo(expectedBuildTime.locations());
        assertThat(expected.sqlMigrationPrefix()).hasValue(configuration.getSqlMigrationPrefix());
        assertThat(expected.repeatableSqlMigrationPrefix()).hasValue(configuration.getRepeatableSqlMigrationPrefix());
        assertThat(expected.table()).hasValue(configuration.getTable());
        assertThat(expected.schemas()).hasValue(List.of(configuration.getSchemas()));

        assertThat(expected.connectRetries()).hasValue(configuration.getConnectRetries());

        assertThat(expected.baselineOnMigrate()).hasValue(configuration.isBaselineOnMigrate());
        assertThat(expected.baselineVersion()).hasValue(configuration.getBaselineVersion().getVersion());
        assertThat(expected.baselineDescription()).hasValue(configuration.getBaselineDescription());
        assertThat(expectedBuildTime.callbacks()).hasValueSatisfying(
                callbacks -> assertThat(configuration.getCallbacks()).hasSameSizeAs(callbacks));
    }

    public void assertDefaultConfigurationSettings(Configuration configuration) {
        FluentConfiguration defaultConfiguration = Flyway.configure();
        assertThat(locations(configuration)).isEqualTo(locations(defaultConfiguration));
        assertThat(configuration.getSqlMigrationPrefix()).isEqualTo(defaultConfiguration.getSqlMigrationPrefix());
        assertThat(configuration.getRepeatableSqlMigrationPrefix())
                .isEqualTo(defaultConfiguration.getRepeatableSqlMigrationPrefix());
        assertThat(configuration.getTable()).isEqualTo(defaultConfiguration.getTable());
        assertThat(configuration.getSchemas()).isEqualTo(defaultConfiguration.getSchemas());

        assertThat(configuration.getConnectRetries()).isEqualTo(defaultConfiguration.getConnectRetries());

        assertThat(configuration.isBaselineOnMigrate()).isEqualTo(defaultConfiguration.isBaselineOnMigrate());
        assertThat(configuration.getBaselineVersion()).isEqualTo(defaultConfiguration.getBaselineVersion());
        assertThat(configuration.getBaselineDescription()).isEqualTo(defaultConfiguration.getBaselineDescription());
        assertThat(configuration.getCallbacks()).hasSameSizeAs(defaultConfiguration.getCallbacks());
    }

    public boolean migrateAtStart(String dataSourceName) {
        return runtimeConfig.datasources().get(dataSourceName).migrateAtStart().orElse(false);
    }

    private static List<String> locations(Configuration configuration) {
        return Arrays.stream(configuration.getLocations()).map(Location::getPath).toList();
    }
}

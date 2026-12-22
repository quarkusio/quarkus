package io.quarkus.datasource.runtime;

import java.util.Set;

/**
 * Helper class that holds the names of the data sources excluded from health checks.
 * <p>
 * This is used by the datasource health check implementations.
 */
public class DataSourceSupport {

    private final Set<String> healthCheckExcludedNames;

    public DataSourceSupport(Set<String> healthCheckExcludedNames) {
        this.healthCheckExcludedNames = healthCheckExcludedNames;
    }

    public Set<String> getHealthCheckExcludedNames() {
        return healthCheckExcludedNames;
    }
}

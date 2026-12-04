package io.quarkus.smallrye.health.deployment.spi;

import io.quarkus.builder.item.MultiBuildItem;

public final class HealthBuildItem extends MultiBuildItem {

    private final String healthCheckClass;

    private final boolean enabled;

    /**
     * @param healthCheckClass the name of the health check class, needs to implement
     *        {@link org.eclipse.microprofile.health.HealthCheck}
     * @param enabled whether the check is enabled
     */
    public HealthBuildItem(String healthCheckClass, boolean enabled) {
        this.healthCheckClass = healthCheckClass;
        this.enabled = enabled;
    }

    public String getHealthCheckClass() {
        return this.healthCheckClass;
    }

    public boolean isEnabled() {
        return enabled;
    }

}

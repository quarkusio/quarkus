package io.quarkus.mongodb.deployment;

import io.quarkus.runtime.annotations.ConfigDocSection;
import io.quarkus.runtime.annotations.ConfigGroup;

/**
 * The build time configuration of a single MongoDB client.
 */
@ConfigGroup
public interface MongoPerClientBuildTimeConfig {
    /**
     * Dev Services.
     * <p>
     * Dev Services allows Quarkus to automatically start MongoDB in dev and test mode.
     */
    @ConfigDocSection(generated = true)
    DevServicesBuildTimeConfig devservices();
}

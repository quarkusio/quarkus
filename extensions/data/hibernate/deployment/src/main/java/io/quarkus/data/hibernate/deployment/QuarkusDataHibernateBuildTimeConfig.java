package io.quarkus.data.hibernate.deployment;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Build-time configuration of Quarkus Data with Hibernate.
 */
@ConfigRoot(phase = ConfigPhase.BUILD_TIME)
@ConfigMapping(prefix = "quarkus.data.hibernate")
public interface QuarkusDataHibernateBuildTimeConfig {

    /**
     * Whether to skip the check that entities and repositories were compiled with the
     * {@code io.quarkus:quarkus-data-processor} annotation processor.
     * <p>
     * Only set this if the check is wrong for your application, and please report it to the Quarkus project.
     * The same check performed by the Maven and Gradle plugins before compiling is disabled with the
     * {@code quarkus.data.hibernate.skip-processor-check} system property.
     */
    @WithDefault("false")
    boolean skipProcessorCheck();
}

package io.quarkus.bootstrap.model;

import java.util.Locale;

import io.quarkus.bootstrap.BootstrapConstants;

/**
 * The launch mode an application model is being resolved for.
 * <p>
 * This corresponds to {@code io.quarkus.runtime.LaunchMode}, which lives in the Quarkus core runtime
 * and is therefore not visible to the bootstrap resolver. Only the distinctions that affect dependency
 * resolution are represented here.
 */
public enum AppModelLaunchMode {

    /**
     * A production build.
     */
    PROD(BootstrapConstants.CONDITIONAL_PROD_DEPENDENCIES, "prod"),
    /**
     * Dev mode, such as {@code quarkus:dev}.
     */
    DEV(BootstrapConstants.CONDITIONAL_DEV_DEPENDENCIES, "dev"),
    /**
     * A test run.
     */
    TEST(BootstrapConstants.CONDITIONAL_TEST_DEPENDENCIES, "test"),
    /**
     * A production build that is launched by the build tool, such as {@code quarkus:run}. It uses the
     * production profile, but unlike {@link #PROD} it does support dev services.
     */
    RUN(BootstrapConstants.CONDITIONAL_RUN_DEPENDENCIES, "run");

    private final String conditionalDependenciesProperty;
    private final String name;

    AppModelLaunchMode(String conditionalDependenciesProperty, String name) {
        this.conditionalDependenciesProperty = conditionalDependenciesProperty;
        this.name = name;
    }

    /**
     * Parses a launch mode name as it may appear in plugin configuration or on a build tool
     * command line. Matching is case-insensitive.
     *
     * @param name launch mode name
     * @return the matching launch mode
     * @throws IllegalArgumentException if the name does not match a launch mode
     */
    public static AppModelLaunchMode of(String name) {
        var normalized = name.trim().toLowerCase(Locale.ROOT);
        for (var mode : values()) {
            if (mode.name.equals(normalized)) {
                return mode;
            }
        }
        throw new IllegalArgumentException(
                "'" + name + "' is not a launch mode, expected one of prod, dev, test or run");
    }

    /**
     * The name of this mode.
     *
     * @return name of this mode
     */
    public String getName() {
        return name;
    }

    /**
     * Extension descriptor property listing conditional dependencies enabled in this launch mode.
     *
     * @return extension descriptor property name
     */
    public String getConditionalDependenciesProperty() {
        return conditionalDependenciesProperty;
    }
}

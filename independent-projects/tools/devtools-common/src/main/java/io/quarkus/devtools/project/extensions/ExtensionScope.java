package io.quarkus.devtools.project.extensions;

/**
 * A dependency scope abstraction for an extension added to a project, mapped by each build
 * tool to its own construct, for example a Maven dependency scope or a Gradle dependency
 * configuration.
 * <p>
 * This controls which classpath(s) the build tool puts the extension on;
 * at runtime, Quarkus is guided by the build files, not anything directly related to this class.
 * <p>
 * In the future, this could also include a dev + test combo.
 */
public enum ExtensionScope {

    /**
     * Available on all classpaths (main, and test where applicable).
     * Maps to the Maven {@code compile} scope and the Gradle {@code implementation} configuration.
     */
    ALL,

    /**
     * Available on the test classpath only.
     * Maps to the Maven {@code test} scope and the Gradle {@code testImplementation} configuration.
     */
    TEST
}

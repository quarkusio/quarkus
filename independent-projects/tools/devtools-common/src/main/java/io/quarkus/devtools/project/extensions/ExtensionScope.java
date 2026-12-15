package io.quarkus.devtools.project.extensions;

/**
 * The Quarkus launch modes an extension added to a project should be available in.
 * <p>
 * Each build tool maps a scope to its own construct, for example a Maven dependency scope
 * or a Gradle dependency configuration.
 * <p>
 * In the future, this could also include a dev + test combo.
 */
public enum ExtensionScope {

    /**
     * Available in all launch modes (production, development and test).
     * Maps to the Maven {@code compile} scope and the Gradle {@code implementation} configuration.
     */
    ALL,

    /**
     * Available in test mode only.
     * Maps to the Maven {@code test} scope and the Gradle {@code testImplementation} configuration.
     */
    TEST
}

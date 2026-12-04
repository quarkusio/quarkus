package io.quarkus.bootstrap;

/**
 * @deprecated the {@code quarkus.debug.*} properties are now read from the {@code io.quarkus.deployment.DebugConfig}
 *             config mapping, so they can be set with any configuration source. Inject {@code DebugConfig} in build
 *             steps instead.
 */
@Deprecated(since = "4.1", forRemoval = true)
public final class BootstrapDebug {

    // We're exposing the configuration properties as methods and not constants,
    // because in the case of tests, the system property could change over the life of the JVM.

    public static String debugClassesDir() {
        return System.getProperty("quarkus.debug.generated-classes-dir");
    }

    public static String transformedClassesDir() {
        return System.getProperty("quarkus.debug.transformed-classes-dir");
    }

    public static String debugSourcesDir() {
        return System.getProperty("quarkus.debug.generated-sources-dir");
    }

    private BootstrapDebug() {
    }

}

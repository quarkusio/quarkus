package io.quarkus.deployment.pkg.builditem;

/**
 * Represents the type of JVM startup archive to be produced
 */
public enum JvmStartupOptimizerArchiveType {
    AppCDS("-XX:SharedArchiveFile"),
    AOT("-XX:AOTCache"),
    SCC("-Xshareclasses") {
        @Override
        public String getJvmArgument(String archive) {
            // without nonFatal, the JVM doesn't start if it can't use the cache
            return getJvmFlag() + ":name=" + SCC_NAME + ",cacheDir=" + archive + ",readonly,nonFatal";
        }
    };

    /**
     * The name of the cache inside the SCC directory, it must be the same when recording and when running the application
     */
    public static final String SCC_NAME = "quarkus-app";

    private final String jvmFlag;

    JvmStartupOptimizerArchiveType(String jvmFlag) {
        this.jvmFlag = jvmFlag;
    }

    public String getJvmFlag() {
        return jvmFlag;
    }

    /**
     * @param archive the path of the archive, as seen by the JVM running the application
     * @return the JVM argument that makes the application use the archive
     */
    public String getJvmArgument(String archive) {
        return jvmFlag + "=" + archive;
    }
}

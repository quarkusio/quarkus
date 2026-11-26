package io.quarkus.test.junit;

import io.quarkus.runtime.graal.GraalVM;

public enum GraalVMVersion {
    /**
     * @deprecated This version is older than the minimum GraalVM version that Quarkus supports.
     */
    @Deprecated(forRemoval = true, since = "4.1")
    GRAALVM_23_1_0(GraalVM.Version.VERSION_23_1_0),
    /**
     * @deprecated This version is older than the minimum GraalVM version that Quarkus supports.
     */
    @Deprecated(forRemoval = true, since = "4.1")
    GRAALVM_24_0_0(GraalVM.Version.VERSION_24_0_0),
    /**
     * @deprecated This version is older than the minimum GraalVM version that Quarkus supports.
     */
    @Deprecated(forRemoval = true, since = "4.1")
    GRAALVM_24_0_999(GraalVM.Version.VERSION_24_0_999),
    /**
     * @deprecated This version is older than the minimum GraalVM version that Quarkus supports.
     */
    @Deprecated(forRemoval = true, since = "4.1")
    GRAALVM_24_1_0(GraalVM.Version.VERSION_24_1_0),
    /**
     * @deprecated This version is older than the minimum GraalVM version that Quarkus supports.
     */
    @Deprecated(forRemoval = true, since = "4.1")
    GRAALVM_24_1_999(GraalVM.Version.VERSION_24_1_999),
    /**
     * @deprecated This version is older than the minimum GraalVM version that Quarkus supports.
     */
    @Deprecated(forRemoval = true, since = "4.1")
    GRAALVM_24_2_0(GraalVM.Version.VERSION_24_2_0),
    /**
     * GraalVM 25.0.4.
     */
    GRAALVM_25_0_4(GraalVM.Version.VERSION_25_0_4),
    /**
     * GraalVM 25.1.0.
     */
    GRAALVM_25_1_0(GraalVM.Version.VERSION_25_1_0);

    private final GraalVM.Version version;

    GraalVMVersion(GraalVM.Version version) {
        this.version = version;
    }

    public GraalVM.Version getVersion() {
        return version;
    }

    @Override
    public String toString() {
        return "GraalVMVersion{" +
                "version=" + version.getVersionAsString() +
                '}';
    }
}

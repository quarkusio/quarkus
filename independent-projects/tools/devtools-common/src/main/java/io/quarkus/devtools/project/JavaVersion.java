package io.quarkus.devtools.project;

import java.util.List;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import io.quarkus.devtools.messagewriter.MessageWriter;

public final class JavaVersion {

    public static final JavaVersion NA = new JavaVersion();

    private final String version;

    private JavaVersion() {
        this(null);
    }

    public JavaVersion(String version) {
        if (version != null && version.startsWith("1.")) {
            this.version = version.substring(2);
        } else {
            this.version = version;
        }
    }

    public boolean isEmpty() {
        return version == null;
    }

    public boolean isPresent() {
        return version != null;
    }

    public String getVersion() {
        return version;
    }

    public int getAsInt() {
        if (version == null) {
            throw new IllegalStateException("Version is not available and can't be parsed as an integer.");
        }
        return Integer.parseInt(version);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o)
            return true;
        if (o == null || getClass() != o.getClass())
            return false;
        JavaVersion that = (JavaVersion) o;
        return Objects.equals(version, that.version);
    }

    @Override
    public int hashCode() {
        return Objects.hash(version);
    }

    @Override
    public String toString() {
        return isEmpty() ? "NA" : version;
    }

    // ordering is important here, so let's keep them ordered
    // this is the list of the LTS versions the tooling is able to target, it is not the Java baseline of this
    // Quarkus version: the minimum Java version a project may use is defined by the targeted platform through the
    // minimum-java-version property of its catalog
    public static final SortedSet<Integer> JAVA_VERSIONS_LTS = new TreeSet<>(List.of(17, 21, 25));
    // minimum Java version used when the targeted platform doesn't declare one
    public static final int DEFAULT_JAVA_VERSION = 21;
    public static final String DEFAULT_JAVA_VERSION_FOR_EXTENSION = "21";
    public static final int MAX_LTS_SUPPORTED_BY_KOTLIN = 25;
    public static final String DETECT_JAVA_RUNTIME_VERSION = "<<detect java runtime version>>";
    public static final Pattern JAVA_VERSION_PATTERN = Pattern.compile("(\\d+)(?:\\..*)?");

    public static int determineBestJavaLtsVersion() {
        return determineBestJavaLtsVersion(Runtime.version().feature());
    }

    public static SortedSet<Integer> getCompatibleLTSVersions(JavaVersion minimumJavaVersion) {
        if (minimumJavaVersion.isEmpty()) {
            return JAVA_VERSIONS_LTS;
        }
        return JAVA_VERSIONS_LTS.stream()
                .filter(v -> v >= minimumJavaVersion.getAsInt())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    public static int determineBestJavaLtsVersion(int runtimeVersion) {
        return determineBestJavaLtsVersion(runtimeVersion, DEFAULT_JAVA_VERSION);
    }

    /**
     * Determines the most appropriate LTS version for the given Java version, never going below the minimum Java
     * version supported by the targeted platform.
     */
    public static int determineBestJavaLtsVersion(int runtimeVersion, int minimumJavaVersion) {
        int bestLtsVersion = -1;
        for (int ltsVersion : JAVA_VERSIONS_LTS) {
            if (ltsVersion > runtimeVersion) {
                break;
            }
            bestLtsVersion = ltsVersion;
        }
        if (bestLtsVersion < minimumJavaVersion) {
            // the targeted platform requires a more recent Java version, let's use the oldest one it supports
            bestLtsVersion = JAVA_VERSIONS_LTS.tailSet(minimumJavaVersion).stream().findFirst()
                    .orElse(minimumJavaVersion);
        }
        return bestLtsVersion;
    }

    public static String computeJavaVersion(SourceType sourceType, String inputJavaVersion) {
        return computeJavaVersion(sourceType, inputJavaVersion, JavaVersion.NA, MessageWriter.info());
    }

    /**
     * Computes the Java version a new project should target.
     *
     * @param sourceType the source type of the project
     * @param inputJavaVersion the Java version requested by the user, {@link #DETECT_JAVA_RUNTIME_VERSION} or
     *        {@code null} to detect it from the current runtime
     * @param minimumJavaVersion the minimum Java version supported by the targeted platform, as declared by its
     *        catalog, or an empty {@link JavaVersion} if it is unknown, in which case
     *        {@link #DEFAULT_JAVA_VERSION} is used
     * @param log the writer used to warn about a requested version the targeted platform doesn't support
     */
    public static String computeJavaVersion(SourceType sourceType, String inputJavaVersion,
            JavaVersion minimumJavaVersion, MessageWriter log) {
        Integer javaFeatureVersionTarget = null;

        if (inputJavaVersion != null && !DETECT_JAVA_RUNTIME_VERSION.equals(inputJavaVersion)) {
            // Probably too much as we should push only the feature version but let's be as thorough as we used to be
            Matcher matcher = JAVA_VERSION_PATTERN.matcher(inputJavaVersion);
            if (matcher.matches()) {
                javaFeatureVersionTarget = Integer.valueOf(matcher.group(1));
            }
        }

        final boolean explicitlyRequested = javaFeatureVersionTarget != null;
        if (javaFeatureVersionTarget == null) {
            javaFeatureVersionTarget = Runtime.version().feature();
        }

        final int minimum = minimumJavaVersion.isEmpty() ? DEFAULT_JAVA_VERSION : minimumJavaVersion.getAsInt();
        int bestJavaLtsVersion = determineBestJavaLtsVersion(javaFeatureVersionTarget, minimum);

        if (SourceType.KOTLIN.equals(sourceType)
                && bestJavaLtsVersion > MAX_LTS_SUPPORTED_BY_KOTLIN) {
            bestJavaLtsVersion = MAX_LTS_SUPPORTED_BY_KOTLIN;
        }

        if (explicitlyRequested && javaFeatureVersionTarget < minimum) {
            log.warn("Java %s is not supported, the minimum supported version is Java %s: using Java %s instead",
                    javaFeatureVersionTarget, minimum, bestJavaLtsVersion);
        }
        return String.valueOf(bestJavaLtsVersion);
    }
}

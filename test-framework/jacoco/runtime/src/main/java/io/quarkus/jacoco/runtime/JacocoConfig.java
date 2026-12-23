package io.quarkus.jacoco.runtime;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import io.quarkus.runtime.annotations.ConfigDocDefault;
import io.quarkus.runtime.annotations.ConfigDocMapKey;
import io.quarkus.runtime.annotations.ConfigDocSection;
import io.quarkus.runtime.annotations.ConfigGroup;
import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigRoot(phase = ConfigPhase.BUILD_AND_RUN_TIME_FIXED)
@ConfigMapping(prefix = "quarkus.jacoco")
public interface JacocoConfig {

    static final String JACOCO_QUARKUS_EXEC = "jacoco-quarkus.exec";
    static final String JACOCO_REPORT = "jacoco-report";
    static final String TARGET_JACOCO_QUARKUS_EXEC = "target/" + JACOCO_QUARKUS_EXEC;
    static final String TARGET_JACOCO_REPORT = "target/" + JACOCO_REPORT;

    /**
     * Whether or not the Jacoco extension is enabled.
     */
    @WithDefault("true")
    boolean enabled();

    /**
     * The Jacoco data file.
     * The path can be relative (to the project/module root) or absolute.
     */
    @ConfigDocDefault(TARGET_JACOCO_QUARKUS_EXEC)
    Optional<String> dataFile();

    /**
     * Whether to reuse ({@code true}) or delete ({@code false}) the Jacoco
     * data file on each run.
     */
    @WithDefault("false")
    boolean reuseDataFile();

    /**
     * If Quarkus should generate the Jacoco report
     */
    @WithDefault("true")
    boolean report();

    /**
     * Report formats to generate.
     */
    @WithDefault("html,xml,csv")
    Set<ReportFormat> formats();

    /**
     * Encoding of the generated reports.
     */
    @WithDefault("UTF-8")
    String outputEncoding();

    /**
     * Name of the report. Used as the root node title in HTML reports, the report name in XML reports, and the group name in
     * CSV reports.
     */
    @WithDefault("${quarkus.application.name}")
    Optional<String> title();

    /**
     * Footer text used in HTML report pages. Only applies when {@code html} is included in {@code quarkus.jacoco.formats}.
     */
    Optional<String> footer();

    /**
     * Encoding of the source files.
     */
    @WithDefault("UTF-8")
    String sourceEncoding();

    /**
     * A list of class files to include in the report. May use wildcard
     * characters (* and ?). When not specified everything will be included.
     * <p>
     * For instance:
     * <ul>
     * <li><code>&#42;&#42;/fo/&#42;&#42;/&#42;</code> targets all classes under fo and sub packages</li>
     * <li><code>&#42;&#42;/bar/&#42;</code> targets all classes directly under bar</li>
     * <li><code>&#42;&#42;/&#42;BAR&#42;.class</code> targets classes that contain BAR in their name regardless of path</li>
     * </ul>
     */
    @WithDefault("**")
    List<String> includes();

    /**
     * A list of class files to exclude from the report. May use wildcard
     * characters (* and ?). When not specified nothing will be excluded.
     * <p>
     * For instance:
     * <ul>
     * <li><code>&#42;&#42;/fo/&#42;&#42;/&#42;</code> targets all classes under fo and sub packages</li>
     * <li><code>&#42;&#42;/bar/&#42;</code> targets all classes directly under bar</li>
     * <li><code>&#42;&#42;/&#42;BAR&#42;.class</code> targets classes that contain BAR in their name regardless of path</li>
     * </ul>
     */
    Optional<List<String>> excludes();

    /**
     * The location of the report files.
     * The path can be relative (to the project/module root) or absolute.
     */
    @ConfigDocDefault(TARGET_JACOCO_REPORT)
    Optional<String> reportLocation();

    /**
     * Artifacts that should be instrumented.
     * <p>
     * By default, all application archives are instrumented. This property allows for fine-grained configuration. It
     * is also necessary for extension authors, because runtime modules are usually not application archives.
     */
    @ConfigDocSection
    @ConfigDocMapKey("dependency-name")
    Map<String, IndexDependencyConfig> instrumentArtifacts();

    /**
     * If set to {@code true} then the report data (source directories and class files) are aggregated so that a single report
     * can be generated.
     */
    @WithDefault("false")
    boolean aggregateReportData();

    enum ReportFormat {
        HTML,
        XML,
        CSV
    }

    // Implementation note: we can't reuse the io.quarkus.deployment.index.IndexDependencyConfig
    // as it lives in the deployment module
    @ConfigGroup
    public interface IndexDependencyConfig {

        /**
         * The maven groupId of the artifact.
         */
        String groupId();

        /**
         * The maven artifactId of the artifact (optional).
         */
        Optional<String> artifactId();

        /**
         * The maven classifier of the artifact (optional).
         */
        Optional<String> classifier();

    }
}

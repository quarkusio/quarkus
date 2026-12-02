package io.quarkus.gradle.tasks;

import static io.quarkus.gradle.util.CustomFileSystemOperations.deleteFileIfExists;
import static io.smallrye.common.expression.Expression.Flag.DOUBLE_COLON;
import static io.smallrye.common.expression.Expression.Flag.LENIENT_SYNTAX;
import static io.smallrye.common.expression.Expression.Flag.NO_SMART_BRACES;
import static io.smallrye.common.expression.Expression.Flag.NO_TRIM;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskContainer;
import org.gradle.jvm.tasks.Jar;
import org.gradle.util.GradleVersion;
import org.gradle.work.DisableCachingByDefault;
import org.gradle.workers.WorkQueue;

import io.quarkus.bootstrap.model.ApplicationModel;
import io.quarkus.deployment.pkg.PackageConfig;
import io.quarkus.gradle.tasks.services.ForcedPropertieBuildService;
import io.quarkus.gradle.tasks.worker.BuildWorker;
import io.quarkus.gradle.tooling.ToolingUtils;
import io.quarkus.gradle.util.CustomFileSystemOperations;
import io.quarkus.maven.dependency.ResolvedDependency;
import io.smallrye.common.expression.Expression;

/**
 * Base class for the {@link QuarkusBuildDependencies}, {@link QuarkusBuildCacheableAppParts}, {@link QuarkusBuild} tasks
 */
@DisableCachingByDefault(because = "Not cacheable")
public abstract class QuarkusBuildTask extends QuarkusTaskWithExtensionView {
    private static final String QUARKUS_BUILD_DIR = "quarkus-build";
    private static final String QUARKUS_BUILD_GEN_DIR = QUARKUS_BUILD_DIR + "/gen";
    private static final String QUARKUS_BUILD_APP_DIR = QUARKUS_BUILD_DIR + "/app";
    private static final String QUARKUS_BUILD_DEP_DIR = QUARKUS_BUILD_DIR + "/dep";
    static final String QUARKUS_ARTIFACT_PROPERTIES = "quarkus-artifact.properties";
    static final String NATIVE_SOURCES = "native-sources";

    @Internal
    public abstract Property<ForcedPropertieBuildService> getAdditionalForcedProperties();

    private final Provider<Boolean> preservesJarTimestamps;

    // Captured at configuration time so that abort() does not have to call Task.getProject() at execution time,
    // which is deprecated and scheduled for removal in Gradle 10. Transient: never serialized into the configuration
    // cache (abort() is only reachable from the non-cacheable Deploy task).
    private final transient TaskContainer taskContainer;

    QuarkusBuildTask(String description, boolean compatible) {
        super(description, compatible);

        this.taskContainer = getProject().getTasks();
        this.preservesJarTimestamps = getProject().getTasks()
                .named(JavaPlugin.JAR_TASK_NAME, Jar.class)
                .map(Jar::isPreserveFileTimestamps)
                .orElse(getProject().getProviders().provider(() -> false));

    }

    @Internal
    public abstract Property<CustomFileSystemOperations> getFileSystemOperationsProvider();

    @Internal
    public CustomFileSystemOperations getFileSystemOperations() {
        return getFileSystemOperationsProvider().get();
    }

    @Classpath
    public FileCollection getClasspath() {
        return classpath;
    }

    private FileCollection classpath = getProject().getObjects().fileCollection();

    public void setCompileClasspath(FileCollection compileClasspath) {
        this.classpath = compileClasspath;
    }

    @Input
    public abstract MapProperty<String, String> getCachingRelevantInput();

    @Input
    public abstract Property<Boolean> getJarEnabled();

    @Input
    public abstract Property<Boolean> getNativeEnabled();

    @Input
    public abstract Property<Boolean> getNativeSourcesOnly();

    @Internal
    public abstract Property<String> getRunnerSuffix();

    @Internal
    public abstract Property<String> getRunnerName();

    @Internal
    public abstract Property<Path> getOutputDirectory();

    @Input
    public abstract Property<PackageConfig.JarConfig.JarType> getJarType();

    PackageConfig.JarConfig.JarType jarType() {
        return getJarType().get();
    }

    boolean jarEnabled() {
        return getJarEnabled().get() && !nativeBuildTask();
    }

    boolean nativeEnabled() {
        return getNativeEnabled().get() || nativeBuildTask();
    }

    /**
     * Whether testNative runs, which enables native once the task graph is known, after the configuration
     * that {@link #getNativeEnabled()} and {@link #getJarEnabled()} come from.
     */
    private boolean nativeBuildTask() {
        return getExtensionView().getNativeBuild().getOrElse(false);
    }

    boolean nativeSourcesOnly() {
        return getNativeSourcesOnly().get();
    }

    Path gradleBuildDir() {
        return buildDir.toPath();
    }

    Path genBuildDir() {
        return gradleBuildDir().resolve(QUARKUS_BUILD_GEN_DIR);
    }

    Path appBuildDir() {
        return gradleBuildDir().resolve(QUARKUS_BUILD_APP_DIR);
    }

    Path depBuildDir() {
        return gradleBuildDir().resolve(QUARKUS_BUILD_DEP_DIR);
    }

    File artifactProperties() {
        return new File(buildDir, QUARKUS_ARTIFACT_PROPERTIES);
    }

    File nativeSources() {
        return new File(buildDir, NATIVE_SOURCES);
    }

    /**
     * "final" location of the "fast-jar".
     */
    File fastJar() {
        return new File(buildDir, outputDirectory());
    }

    /**
     * "final" location of the "uber-jar".
     */
    File runnerJar() {
        return new File(buildDir, runnerJarFileName());
    }

    /**
     * "final" location of the "native" runner.
     */
    File nativeRunner() {
        return new File(buildDir, nativeRunnerFileName());
    }

    String runnerJarFileName() {
        return runnerName() + ".jar";
    }

    String nativeRunnerFileName() {
        return runnerName();
    }

    String runnerName() {
        return runnerBaseName() + runnerSuffix();
    }

    String nativeImageSourceJarDirName() {
        return runnerBaseName() + "-native-image-source-jar";
    }

    String runnerBaseName() {
        return getRunnerName().get();
    }

    String outputDirectory() {
        return getOutputDirectory().get().toString();
    }

    private String runnerSuffix() {
        return getRunnerSuffix().get();

    }

    /**
     * The serialized application model. Internal, since it holds absolute paths: its
     * {@linkplain #getApplicationModelDigest() digest} and the {@linkplain #getDeploymentClasspath() files} it
     * refers to are the inputs.
     */
    @Internal
    public abstract RegularFileProperty getApplicationModel();

    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getApplicationModelDigest();

    /**
     * The artifacts the application model refers to: the runtime classpath and the deployment artifacts of its
     * extensions.
     */
    @Classpath
    public abstract ConfigurableFileCollection getDeploymentClasspath();

    ApplicationModel resolveAppModelForBuild() {
        try {
            return ToolingUtils.deserializeAppModel(getApplicationModel().get().getAsFile().toPath());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Runs the Quarkus-build in the "well known" location, Gradle's {@code build/} directory.
     *
     * <p>
     * It would be easier to run the Quarkus-build directly in {@code build/quarkus-build/gen} to have a "clean
     * target directory", but that breaks already existing Gradle builds for users, which have for example
     * {@code Dockerfile}s that rely on the fact that build artifacts are present in {@code build/}.
     *
     * <p>
     * This requires this method to
     * <ol>
     * <li>"properly" clean the directories that are going to be populated by the Quarkus build, then
     * <li>run the Quarkus build with the target directory {@code build/} and then
     * <li>populate the
     * </ol>
     */
    @SuppressWarnings("deprecation") // legacy JAR
    void generateBuild() {
        Path buildDir = gradleBuildDir();
        Path genDir = genBuildDir();
        if (nativeEnabled()) {
            if (nativeSourcesOnly()) {
                getLogger().info("Building Quarkus app for native (sources only) packaging in {}", genDir);
            } else {
                getLogger().info("Building Quarkus app for native packaging in {}", genDir);
            }
        } else {
            getLogger().info("Building Quarkus app for JAR type {} in {}", jarType(), genDir);
        }

        // Need to delete app-cds.jsa specially, because it's usually read-only and Gradle's delete file-system
        // operation doesn't delete "read only" files :(
        deleteFileIfExists(genDir.resolve(outputDirectory()).resolve("app-cds.jsa"));
        getFileSystemOperations().delete(delete -> {
            // Caching and "up-to-date" checks depend on the inputs, this 'delete()' should ensure that the up-to-date
            // checks work against "clean" outputs, considering that the outputs depend on the package-type.
            delete.delete(genDir);

            // Delete directories inside Gradle's build/ dir that are going to be populated by the Quarkus build.
            if (nativeEnabled()) {
                if (jarEnabled()) {
                    throw QuarkusBuild.nativeAndJar();
                }
                delete.delete(fastJar());
            } else if (jarEnabled()) {
                switch (jarType()) {
                    case FAST_JAR, AOT_JAR -> {
                        delete.delete(buildDir.resolve(nativeImageSourceJarDirName()));
                        delete.delete(fastJar());
                    }
                    case LEGACY_JAR -> delete.delete(buildDir.resolve("lib"));
                    case MUTABLE_JAR, UBER_JAR -> {
                    }
                }
            }
        });

        ApplicationModel appModel = resolveAppModelForBuild();
        Map<String, String> quarkusProperties = new HashMap<>(effectiveProvider()
                .buildEffectiveConfiguration(appModel, getAdditionalForcedProperties().get().getProperties())
                .getQuarkusValues());
        Map<String, String> buildSystemProperties = buildSystemProperties(appModel.getAppArtifact(), quarkusProperties);
        if (nativeEnabled() && !jarEnabled()) {
            // The JAR package may only be disabled by default (see NativeJarEnabledDefaultValueConfigInterceptor),
            // so the Quarkus build must be told explicitly to not build it. Set it in both the forked system
            // properties and the build system properties, so it also applies when the worker is not process isolated
            quarkusProperties.put("quarkus.package.jar.enabled", "false");
            buildSystemProperties.put("quarkus.package.jar.enabled", "false");
        }

        if (nativeEnabled()) {
            if (nativeSourcesOnly()) {
                getLogger().info("Starting Quarkus application build for native (sources only) packaging");
            } else {
                getLogger().info("Starting Quarkus application build for native packaging");
            }
        } else {
            getLogger().info("Starting Quarkus application build for JAR type {}", jarType());
        }

        if (getLogger().isEnabled(LogLevel.INFO)) {
            getLogger().info("Effective properties: {}",
                    quarkusProperties.entrySet().stream()
                            .map(Object::toString)
                            .sorted()
                            .collect(Collectors.joining("\n    ", "\n    ", "")));
        }

        WorkQueue workQueue = workQueue(quarkusProperties, getExtensionView().getBuildForkOptions().get());

        workQueue.submit(BuildWorker.class, params -> {
            params.getBuildSystemProperties().putAll(buildSystemProperties);
            params.getForkedSystemProperties().putAll(quarkusProperties);
            params.getProcessIsolated().set(isWorkerProcessIsolated());
            params.getBaseName().set(getExtensionView().getFinalName());
            params.getTargetDirectory().set(buildDir.toFile());
            params.getAppModel().set(appModel);
            params.getGradleVersion().set(GradleVersion.current().getVersion());
        });

        workQueue.await();

        // Copy built artifacts from `build/` into `build/quarkus-build/gen/`
        getFileSystemOperations().copyPreservingTimestamps(copy -> {
            copy.from(buildDir);
            copy.into(genDir);
            if (nativeEnabled()) {
                if (jarEnabled()) {
                    throw QuarkusBuild.nativeAndJar();
                }
                if (nativeSourcesOnly()) {
                    copy.include(QUARKUS_ARTIFACT_PROPERTIES);
                    copy.include(nativeImageSourceJarDirName() + "/**");
                } else {
                    copy.include(nativeRunnerFileName());
                    copy.include(nativeImageSourceJarDirName() + "/**");
                    copy.include(outputDirectory() + "/**");
                    copy.include(QUARKUS_ARTIFACT_PROPERTIES);
                }
            } else if (jarEnabled()) {
                switch (jarType()) {
                    case FAST_JAR, AOT_JAR -> {
                        copy.include(outputDirectory() + "/**");
                        copy.include(QUARKUS_ARTIFACT_PROPERTIES);
                    }
                    case LEGACY_JAR -> {
                        copy.include("lib/**");
                        copy.include(QUARKUS_ARTIFACT_PROPERTIES);
                        copy.include(runnerJarFileName());
                    }
                    case MUTABLE_JAR, UBER_JAR -> {
                        copy.include(QUARKUS_ARTIFACT_PROPERTIES);
                        copy.include(runnerJarFileName());
                    }
                }
            }
        });
    }

    void abort(String message) {
        abort(message, null);
    }

    void abort(String message, Throwable cause) {
        // Disable the remaining tasks, such as the quarkusBuild finalizer, so that they do not run after the failure
        taskContainer.stream()
                .filter(t -> t != this)
                .filter(t -> !t.getState().getExecuted()).forEach(t -> {
                    t.setEnabled(false);
                });
        throw new GradleException(message, cause);
    }

    /**
     * Filters resolved Gradle configuration for properties in the Quarkus namespace
     * (as in start with <code>quarkus.</code>). This avoids exposing configuration that may contain secrets or
     * passwords not related to Quarkus (for instance environment variables storing sensitive data for other systems).
     *
     * @param appArtifact the application dependency to retrive the quarkus application name and version.
     * @return a filtered view of the configuration only with <code>quarkus.</code> names.
     */
    protected Map<String, String> buildSystemProperties(ResolvedDependency appArtifact, Map<String, String> quarkusProperties) {
        Map<String, String> buildSystemProperties = new HashMap<>();
        buildSystemProperties.putIfAbsent("quarkus.application.name", appArtifact.getArtifactId());
        buildSystemProperties.putIfAbsent("quarkus.application.version", appArtifact.getVersion());

        // pass the value of TarCopyAction.CONSTANT_TIME_FOR_TAR_ENTRIES to Quarkus packaging subsystem
        if (!preservesJarTimestamps.get()) {
            buildSystemProperties.putIfAbsent("quarkus.package.output-timestamp", "1970-01-02T00:00:00Z");
        }

        for (Map.Entry<String, String> entry : getExtensionView().getQuarkusBuildProperties().get().entrySet()) {
            if (entry.getKey().startsWith("quarkus.") || entry.getKey().startsWith("platform.quarkus.")) {
                buildSystemProperties.put(entry.getKey(), entry.getValue());
            }
        }
        for (Map.Entry<String, ?> entry : getExtensionView().getProjectProperties().get().entrySet()) {
            if ((entry.getKey().startsWith("quarkus.") || entry.getKey().startsWith("platform.quarkus."))
                    && entry.getValue() != null) {
                buildSystemProperties.put(entry.getKey(), entry.getValue().toString());
            }
        }

        Set<String> quarkusValues = new HashSet<>();
        quarkusValues.addAll(quarkusProperties.values());
        quarkusValues.addAll(buildSystemProperties.values());

        for (String value : quarkusValues) {
            Expression expression = Expression.compile(value, LENIENT_SYNTAX, NO_TRIM, NO_SMART_BRACES, DOUBLE_COLON);
            for (String reference : expression.getReferencedStrings()) {
                String expanded = getExtensionView().getQuarkusBuildProperties().get().get(reference);
                if (expanded != null) {
                    buildSystemProperties.put(reference, expanded);
                    continue;
                }

                expanded = (String) getExtensionView().getProjectProperties().get().get(reference);
                if (expanded != null) {
                    buildSystemProperties.put(reference, expanded);
                }
            }
        }

        return buildSystemProperties;
    }
}

package io.quarkus.maven;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Properties;
import java.util.function.Consumer;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import io.quarkus.bootstrap.BootstrapConstants;
import io.quarkus.bootstrap.app.ApplicationModelSerializer;
import io.quarkus.bootstrap.app.CuratedApplication;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.bootstrap.model.ApplicationModel;
import io.quarkus.bootstrap.util.BootstrapUtils;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ResolvedDependency;
import io.quarkus.paths.PathCollection;
import io.quarkus.paths.PathList;
import io.quarkus.runtime.LaunchMode;

// in the PROCESS_RESOURCES phase because we want the config to be available
// by the time code gen providers are triggered (the resources plugin copies the config files
// to the destination location at the beginning of this phase)
@Mojo(name = "generate-code", defaultPhase = LifecyclePhase.PROCESS_RESOURCES, requiresDependencyResolution = ResolutionScope.COMPILE_PLUS_RUNTIME, threadSafe = true)
public class GenerateCodeMojo extends QuarkusBootstrapMojo {

    /**
     * Skip the execution of this mojo
     */
    @Parameter(defaultValue = "false", property = "quarkus.generate-code.skip", alias = "quarkus.prepare.skip")
    boolean skipSourceGeneration = false;

    /**
     * Application launch mode for which to generate the source code.
     */
    @Parameter(defaultValue = "NORMAL", property = "launchMode")
    String mode;

    @Override
    protected boolean beforeExecute() throws MojoExecutionException, MojoFailureException {
        if (mavenProject().getPackaging().equals(ArtifactCoords.TYPE_POM)) {
            getLog().info("Type of the artifact is POM, skipping build goal");
            return false;
        }
        if (skipSourceGeneration) {
            getLog().info("Skipping Quarkus code generation");
            return false;
        }
        return true;
    }

    @Override
    protected void doExecute() throws MojoExecutionException, MojoFailureException {
        generateCode(getParentDirs(mavenProject().getCompileSourceRoots()),
                path -> mavenProject().addCompileSourceRoot(path.toString()), false);
    }

    void generateCode(PathCollection sourceParents, Consumer<Path> sourceRegistrar, boolean test)
            throws MojoExecutionException {

        checkDataProcessor(mavenProject(), test);
        final LaunchMode launchMode;
        if (test) {
            launchMode = LaunchMode.TEST;
        } else if (mavenSession().getGoals().contains("quarkus:dev")) {
            // if the command was 'compile quarkus:dev' then we'll end up with prod launch mode but we want dev
            launchMode = LaunchMode.DEVELOPMENT;
        } else {
            launchMode = LaunchMode.valueOf(mode);
        }
        if (getLog().isDebugEnabled()) {
            getLog().debug("Bootstrapping Quarkus application in mode " + launchMode);
        }

        ClassLoader originalTccl = Thread.currentThread().getContextClassLoader();
        CuratedApplication curatedApplication = null;
        QuarkusClassLoader deploymentClassLoader = null;
        try {
            curatedApplication = bootstrapApplication(launchMode);
            deploymentClassLoader = curatedApplication.createDeploymentClassLoader();
            Thread.currentThread().setContextClassLoader(deploymentClassLoader);

            final Class<?> codeGenerator = deploymentClassLoader.loadClass("io.quarkus.deployment.CodeGenerator");
            final Method initAndRun = codeGenerator.getMethod("initAndRun", QuarkusClassLoader.class, PathCollection.class,
                    Path.class, Path.class,
                    Consumer.class, ApplicationModel.class, Properties.class, String.class,
                    boolean.class);
            initAndRun.invoke(null, deploymentClassLoader, sourceParents,
                    generatedSourcesDir(test), buildDir().toPath(),
                    sourceRegistrar, curatedApplication.getApplicationModel(), getBuildSystemProperties(false),
                    launchMode.name(),
                    test);
        } catch (Exception any) {
            throw new MojoExecutionException("Quarkus code generation phase has failed", any);
        } finally {
            Thread.currentThread().setContextClassLoader(originalTccl);
            if (deploymentClassLoader != null) {
                deploymentClassLoader.close();
            }
            // In case of the test mode, we can't share the application model with the test plugins, so we are closing it right away,
            // but we are serializing the application model so the test plugins can deserialize it from disk instead of re-initializing
            // the resolver and re-resolving it as part of the test bootstrap
            if (test && curatedApplication != null) {
                var appModel = curatedApplication.getApplicationModel();

                injectTestJvmArgsFromDependencies(appModel.getRuntimeDependencies());

                closeApplication(LaunchMode.TEST);
                if (isSerializeTestModel()) {
                    final int workspaceId = getWorkspaceId();
                    if (workspaceId != 0) {
                        try {
                            Path serializedTestAppModelPath = BootstrapUtils
                                    .getSerializedTestAppModelPath(Path.of(mavenProject().getBuild().getDirectory()));
                            ApplicationModelSerializer.serialize(appModel, serializedTestAppModelPath);

                            //Pass the application model to the Surefire/Failsafe test process as a system property,
                            //so it doesn't have to do a workspace search to find it. Same as we do for Gradle.
                            // Use a relative path to avoid quoting issues with spaces and backslashes
                            // in absolute paths on Windows when passed through Surefire's argLine tokenizer.
                            Path relativeAppModelPath = baseDir().toPath().relativize(serializedTestAppModelPath);
                            Properties properties = mavenProject().getProperties();
                            String argLine = properties.getProperty("argLine", "");
                            properties.setProperty("argLine", argLine +
                                    " -D" + BootstrapConstants.SERIALIZED_TEST_APP_MODEL + "="
                                    + relativeAppModelPath);
                        } catch (IOException e) {
                            getLog().warn("Failed to serialize application model", e);
                        }
                    }
                }
            }
        }
    }

    static void checkDataProcessor(MavenProject project, boolean test) throws MojoExecutionException {
        var goal = test ? "testCompile" : "compile";
        var config = project.getGoalConfiguration("org.apache.maven.plugins", "maven-compiler-plugin", "default-" + goal, goal);
        var paths = config == null ? null : config.getChild("annotationProcessorPaths");
        if (paths != null && project.getArtifactMap().containsKey("io.quarkus:quarkus-data-hibernate")
                && hasProcessor(paths, "org.hibernate.orm", "hibernate-processor")
                && !hasProcessor(paths, "io.quarkus", "quarkus-data-processor")) {
            throw new MojoExecutionException("Quarkus Data detected. Replace org.hibernate.orm:hibernate-processor"
                    + " with io.quarkus:quarkus-data-processor in annotationProcessorPaths (default-" + goal + ").");
        }
    }

    private static boolean hasProcessor(Xpp3Dom paths, String groupId, String artifactId) {
        return Arrays.stream(paths.getChildren()).anyMatch(p -> p.getChild("groupId") != null
                && groupId.equals(p.getChild("groupId").getValue()) && p.getChild("artifactId") != null
                && artifactId.equals(p.getChild("artifactId").getValue()));
    }

    protected boolean isSerializeTestModel() {
        return false;
    }

    protected PathCollection getParentDirs(List<String> sourceDirs) {
        if (sourceDirs.size() == 1) {
            return PathList.of(Path.of(sourceDirs.get(0)).getParent());
        }
        final PathList.Builder builder = PathList.builder();
        for (int i = 0; i < sourceDirs.size(); ++i) {
            final Path parentDir = Path.of(sourceDirs.get(i)).getParent();
            if (!builder.contains(parentDir)) {
                builder.add(parentDir);
            }
        }
        return builder.build();
    }

    private Path generatedSourcesDir(boolean test) {
        return test ? buildDir().toPath().resolve("generated-test-sources") : buildDir().toPath().resolve("generated-sources");
    }

    private static final String QUARKUS_TEST_JVM_CONFIG = "META-INF/quarkus-test-jvm-config.properties";
    private static final String XX_PREFIX = "xx.";
    private static final String STD_PREFIX = "std.";

    private void injectTestJvmArgsFromDependencies(Collection<ResolvedDependency> dependencies) {
        List<String> args = collectTestJvmArgs(dependencies);
        if (args.isEmpty()) {
            return;
        }
        Properties properties = mavenProject().getProperties();
        String argLine = properties.getProperty("argLine", "");
        StringBuilder sb = new StringBuilder(argLine);
        for (String arg : args) {
            if (!argLine.contains(arg)) {
                sb.append(" ").append(arg);
            }
        }
        String newArgLine = sb.toString().trim();
        if (!newArgLine.equals(argLine)) {
            properties.setProperty("argLine", newArgLine);
            if (getLog().isDebugEnabled()) {
                getLog().debug("Injected test JVM args from dependencies: " + args);
            }
        }
    }

    private List<String> collectTestJvmArgs(Collection<ResolvedDependency> dependencies) {
        List<String> args = new ArrayList<>();
        for (ResolvedDependency dep : dependencies) {
            dep.getContentTree().accept(QUARKUS_TEST_JVM_CONFIG, visit -> {
                if (visit == null) {
                    return;
                }
                try (var is = Files.newInputStream(visit.getPath())) {
                    Properties jvmConfig = new Properties();
                    jvmConfig.load(is);
                    if (getLog().isDebugEnabled()) {
                        getLog().debug("Found " + QUARKUS_TEST_JVM_CONFIG + " in "
                                + dep.getGroupId() + ":" + dep.getArtifactId());
                    }
                    args.addAll(parseJvmConfigProperties(jvmConfig));
                } catch (IOException e) {
                    getLog().debug("Failed to read " + QUARKUS_TEST_JVM_CONFIG + " from "
                            + dep.getGroupId() + ":" + dep.getArtifactId() + ": " + e.getMessage());
                }
            });
        }
        return args;
    }

    private static List<String> parseJvmConfigProperties(Properties jvmConfig) {
        List<String> args = new ArrayList<>();
        for (String name : jvmConfig.stringPropertyNames()) {
            String value = jvmConfig.getProperty(name).trim();
            if (name.startsWith(XX_PREFIX)) {
                String optionName = name.substring(XX_PREFIX.length());
                if ("true".equalsIgnoreCase(value)) {
                    args.add("-XX:+" + optionName);
                } else if ("false".equalsIgnoreCase(value)) {
                    args.add("-XX:-" + optionName);
                } else if (!value.isEmpty()) {
                    args.add("-XX:" + optionName + "=" + value);
                }
            } else if (name.startsWith(STD_PREFIX)) {
                String optionName = name.substring(STD_PREFIX.length());
                if (value.isEmpty()) {
                    args.add("--" + optionName);
                } else {
                    args.add("--" + optionName + "=" + value);
                }
            }
        }
        return args;
    }
}

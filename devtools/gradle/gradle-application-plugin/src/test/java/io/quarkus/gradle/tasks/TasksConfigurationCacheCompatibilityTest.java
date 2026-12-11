package io.quarkus.gradle.tasks;

import static io.quarkus.gradle.QuarkusPlugin.DEPLOY_TASK_NAME;
import static io.quarkus.gradle.QuarkusPlugin.QUARKUS_BUILD_APP_PARTS_TASK_NAME;
import static io.quarkus.gradle.QuarkusPlugin.QUARKUS_BUILD_DEP_TASK_NAME;
import static io.quarkus.gradle.QuarkusPlugin.QUARKUS_BUILD_TASK_NAME;
import static io.quarkus.gradle.QuarkusPlugin.QUARKUS_GENERATE_CODE_DEV_TASK_NAME;
import static io.quarkus.gradle.QuarkusPlugin.QUARKUS_GENERATE_CODE_TASK_NAME;
import static io.quarkus.gradle.QuarkusPlugin.QUARKUS_GENERATE_CODE_TESTS_TASK_NAME;
import static io.quarkus.gradle.QuarkusPlugin.QUARKUS_RUN_TASK_NAME;
import static io.quarkus.gradle.QuarkusPlugin.QUARKUS_SHOW_EFFECTIVE_CONFIG_TASK_NAME;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

public class TasksConfigurationCacheCompatibilityTest {

    @TempDir
    Path testProjectDir;

    private static Stream<String> compatibleTasks() {
        return Stream.of(
                QUARKUS_GENERATE_CODE_TASK_NAME,
                QUARKUS_GENERATE_CODE_TESTS_TASK_NAME,
                QUARKUS_GENERATE_CODE_DEV_TASK_NAME,
                QUARKUS_BUILD_DEP_TASK_NAME,
                QUARKUS_BUILD_APP_PARTS_TASK_NAME,
                QUARKUS_SHOW_EFFECTIVE_CONFIG_TASK_NAME,
                QUARKUS_BUILD_TASK_NAME,
                "build");
    }

    /**
     * Tasks that start the application and therefore never return on their own. They cannot be executed from a test,
     * but a dry run still calculates and stores the task graph, which is what configuration cache compatibility
     * means for them.
     */
    private static Stream<String> compatibleApplicationStartingTasks() {
        return Stream.of(QUARKUS_RUN_TASK_NAME);
    }

    private static Stream<String> nonCompatibleQuarkusBuildTasks() {
        return Stream.of(DEPLOY_TASK_NAME);
    }

    @ParameterizedTest
    @MethodSource("compatibleTasks")
    public void configurationCacheIsReusedTest(String taskName) throws IOException, URISyntaxException {
        URL url = getClass().getClassLoader().getResource("io/quarkus/gradle/tasks/configurationcache/main");
        FileUtils.copyDirectory(new File(url.toURI()), testProjectDir.toFile());
        FileUtils.copyFile(new File("../gradle.properties"), testProjectDir.resolve("gradle.properties").toFile());

        buildResult(":help", "--configuration-cache");

        BuildResult firstBuild = buildResult(taskName, "--configuration-cache");
        assertTrue(firstBuild.getOutput().contains("Configuration cache entry stored"));

        BuildResult secondBuild = buildResult(taskName, "--configuration-cache");
        assertTrue(secondBuild.getOutput().contains("Reusing configuration cache."));
    }

    @ParameterizedTest
    @MethodSource("compatibleTasks")
    public void configurationCacheIsReusedWhenProjectIsolationIsUsedTest(String taskName)
            throws IOException, URISyntaxException {
        URL url = getClass().getClassLoader().getResource("io/quarkus/gradle/tasks/configurationcache/main");
        FileUtils.copyDirectory(new File(url.toURI()), testProjectDir.toFile());
        FileUtils.copyFile(new File("../gradle.properties"), testProjectDir.resolve("gradle.properties").toFile());

        buildResult(":help", "--configuration-cache", "-Dorg.gradle.unsafe.isolated-projects=true");

        BuildResult firstBuild = buildResult(taskName, "--configuration-cache", "-Dorg.gradle.unsafe.isolated-projects=true");
        assertTrue(firstBuild.getOutput().contains("Configuration cache entry stored"));

        BuildResult secondBuild = buildResult(taskName, "--configuration-cache", "-Dorg.gradle.unsafe.isolated-projects=true");
        assertTrue(secondBuild.getOutput().contains("Reusing configuration cache."));
    }

    @ParameterizedTest
    @MethodSource("compatibleApplicationStartingTasks")
    public void configurationCacheIsReusedForApplicationStartingTasksTest(String taskName)
            throws IOException, URISyntaxException {
        URL url = getClass().getClassLoader().getResource("io/quarkus/gradle/tasks/configurationcache/main");
        FileUtils.copyDirectory(new File(url.toURI()), testProjectDir.toFile());
        FileUtils.copyFile(new File("../gradle.properties"), testProjectDir.resolve("gradle.properties").toFile());

        buildResult(":help", "--configuration-cache");

        BuildResult firstBuild = buildResult(taskName, Arrays.asList("--configuration-cache", "--dry-run"));
        assertTrue(firstBuild.getOutput().contains("Configuration cache entry stored"));

        BuildResult secondBuild = buildResult(taskName, Arrays.asList("--configuration-cache", "--dry-run"));
        assertTrue(secondBuild.getOutput().contains("Reusing configuration cache."));
    }

    @ParameterizedTest
    @MethodSource("nonCompatibleQuarkusBuildTasks")
    public void quarkusBuildTasksNonCompatibleWithConfigurationCacheNotFail(String taskName)
            throws IOException, URISyntaxException {
        URL url = getClass().getClassLoader().getResource("io/quarkus/gradle/tasks/configurationcache/main");
        FileUtils.copyDirectory(new File(url.toURI()), testProjectDir.toFile());
        FileUtils.copyFile(new File("../gradle.properties"), testProjectDir.resolve("gradle.properties").toFile());

        BuildResult build = buildAndFailResult(taskName, "--no-configuration-cache");
        assertTrue(build.getOutput().contains("Task: " + taskName + " requires extensions: quarkus-kubernetes"));
        assertFalse(build.getOutput().contains("Configuration cache problems found in this build"));
    }

    @ParameterizedTest
    @MethodSource("nonCompatibleQuarkusBuildTasks")
    public void quarkusBuildTasksNonCompatibleWithConfigurationCacheNotFailWhenUsingConfigurationCache(String taskName)
            throws IOException, URISyntaxException {
        URL url = getClass().getClassLoader().getResource("io/quarkus/gradle/tasks/configurationcache/main");
        FileUtils.copyDirectory(new File(url.toURI()), testProjectDir.toFile());
        FileUtils.copyFile(new File("../gradle.properties"), testProjectDir.resolve("gradle.properties").toFile());

        BuildResult build = buildAndFailResult(taskName, "--configuration-cache");
        assertTrue(build.getOutput().contains("Task: " + taskName + " requires extensions: quarkus-kubernetes"));
        assertFalse(build.getOutput().contains("Configuration cache problems found in this build"));
    }

    /**
     * The {@code Task.project} accessor is deprecated when invoked at execution time and is scheduled for removal in
     * Gradle 10. Tasks must therefore not call {@code getProject()} from their {@code @TaskAction} (or anything it
     * reaches). This guards against reintroducing such a call in the (non configuration cache compatible) deploy task.
     */
    @ParameterizedTest
    @MethodSource("nonCompatibleQuarkusBuildTasks")
    public void tasksDoNotInvokeTaskProjectAtExecutionTime(String taskName) throws IOException, URISyntaxException {
        URL url = getClass().getClassLoader().getResource("io/quarkus/gradle/tasks/configurationcache/main");
        FileUtils.copyDirectory(new File(url.toURI()), testProjectDir.toFile());
        FileUtils.copyFile(new File("../gradle.properties"), testProjectDir.resolve("gradle.properties").toFile());

        BuildResult build = buildAndFailResult(taskName, Arrays.asList("--no-configuration-cache", "--warning-mode", "all"));
        assertTrue(build.getOutput().contains("Task: " + taskName + " requires extensions: quarkus-kubernetes"));
        assertFalse(build.getOutput().contains("Invocation of Task.project at execution time has been deprecated"),
                "Tasks must not invoke Task.project at execution time (removed in Gradle 10)");
    }

    @Test
    public void configurationCacheIsReusedWhenUnrelatedSystemPropertyChanges() throws IOException, URISyntaxException {
        URL url = getClass().getClassLoader().getResource("io/quarkus/gradle/tasks/configurationcache/main");
        FileUtils.copyDirectory(new File(url.toURI()), testProjectDir.toFile());
        FileUtils.copyFile(new File("../gradle.properties"), testProjectDir.resolve("gradle.properties").toFile());

        buildResult(":help", "--configuration-cache");

        // First build: store configuration cache entry with -Da=1
        BuildResult firstBuild = buildResult(QUARKUS_BUILD_TASK_NAME,
                Arrays.asList("--configuration-cache", "-Da=1"));
        assertTrue(firstBuild.getOutput().contains("Configuration cache entry stored"),
                "First build should store configuration cache entry");

        // Second build: change unrelated system property to -Da=2
        // The configuration cache should still be reused because the ValueSource filters
        // out non-quarkus system properties from its result.
        BuildResult secondBuild = buildResult(QUARKUS_BUILD_TASK_NAME,
                Arrays.asList("--configuration-cache", "-Da=2"));
        assertTrue(secondBuild.getOutput().contains("Reusing configuration cache."),
                "Configuration cache should be reused when only unrelated system properties change");
    }

    @Test
    public void configurationCacheIsReusedAfterALibraryJarIsRebuilt() throws IOException, URISyntaxException {
        URL url = getClass().getClassLoader().getResource("io/quarkus/gradle/tasks/configurationcache/multi-module");
        FileUtils.copyDirectory(new File(url.toURI()), testProjectDir.toFile());
        FileUtils.copyFile(new File("../gradle.properties"), testProjectDir.resolve("gradle.properties").toFile());
        String appModelTask = ":app:quarkusGenerateAppModel";

        BuildResult firstBuild = buildResult(appModelTask, "--configuration-cache");
        assertEquals(TaskOutcome.SUCCESS, firstBuild.task(":common:jar").getOutcome());
        BuildResult afterLibraryJarWasCreated = buildResult(appModelTask, "--configuration-cache");
        assertTrue(afterLibraryJarWasCreated.getOutput().contains("Reusing configuration cache."),
                "Configuration cache should be reused when the library jar was created by the previous build");

        // a change that keeps the library's ABI, so only the content of the deployment classpath shows it
        Path common = testProjectDir.resolve("common/src/main/java/org/acme/common/Common.java");
        Files.writeString(common, Files.readString(common).replace("return \"common\";", "return \"common-changed\";"));
        BuildResult libraryChanged = buildResult(appModelTask, "--configuration-cache");
        assertEquals(TaskOutcome.SUCCESS, libraryChanged.task(":common:jar").getOutcome());
        assertEquals(TaskOutcome.SUCCESS, libraryChanged.task(appModelTask).getOutcome(),
                "The application model should be rebuilt in the build that rebuilds the library jar");

        BuildResult afterLibraryJarWasRebuilt = buildResult(appModelTask, "--configuration-cache");
        assertTrue(afterLibraryJarWasRebuilt.getOutput().contains("Reusing configuration cache."),
                "Configuration cache should be reused when the library jar was rebuilt by the previous build");
        assertEquals(TaskOutcome.UP_TO_DATE, afterLibraryJarWasRebuilt.task(appModelTask).getOutcome());
    }

    private BuildResult buildResult(String task, String configurationCacheCommand) {
        return buildResult(task, List.of(configurationCacheCommand));
    }

    private BuildResult buildResult(String task, String firstExtraArg, String secondExtraArg) {
        return buildResult(task, List.of(firstExtraArg, secondExtraArg));
    }

    private BuildResult buildResult(String task, List<String> extraArgs) {
        return gradleRunner(task, extraArgs).build();
    }

    private BuildResult buildAndFailResult(String task, String extraArg) {
        return buildAndFailResult(task, List.of(extraArg));
    }

    private BuildResult buildAndFailResult(String task, List<String> extraArgs) {
        return gradleRunner(task, extraArgs).buildAndFail();
    }

    private GradleRunner gradleRunner(String task, List<String> extraArgs) {
        List<String> args = new java.util.ArrayList<>();
        args.add(task);
        args.add("--info");
        args.add("--stacktrace");
        args.add("--build-cache");
        args.addAll(extraArgs);
        return GradleRunner.create()
                .withPluginClasspath()
                .withProjectDir(testProjectDir.toFile())
                .withArguments(args);
    }
}

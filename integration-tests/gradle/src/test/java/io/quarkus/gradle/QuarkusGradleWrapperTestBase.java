package io.quarkus.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.assertj.core.api.Assertions;

public class QuarkusGradleWrapperTestBase extends QuarkusGradleTestBase {

    private static final String GRADLE_WRAPPER_WINDOWS = "gradlew.bat";
    private static final String GRADLE_WRAPPER_UNIX = "./gradlew";
    private static final String MAVEN_REPO_LOCAL = "maven.repo.local";
    private static final String QUARKUS_TEST_GRADLE_WRAPPER_VERSION = "quarkus-test-gradle-wrapper-version";

    private Map<String, String> systemProps;

    private boolean configurationCacheEnable = true;
    private boolean noWatchFs = true;
    private boolean useSharedDaemon = true;

    @Override
    protected File getProjectDir(String projectName) {
        return getProjectDir(projectName, getTestProjectNameSuffix());
    }

    /**
     * Returns a suffix for a test project directory name based on the requested Gradle wrapper version.
     * If a Gradle wrapper version was not configured, the suffix will be null.
     * Otherwise, it will be {@code -wrapper-${quarkus-test-gradle-wrapper-version}}.
     *
     * @return test project directory suffix or null
     */
    private static String getTestProjectNameSuffix() {
        var wrapperVersion = getRequestedWrapperVersion();
        return wrapperVersion == null ? null : "-wrapper-" + wrapperVersion;
    }

    /**
     * Returns configured Gradle wrapper version for a test or null, in case it wasn't configured.
     *
     * @return configured Gradle wrapper version or null
     */
    private static String getRequestedWrapperVersion() {
        return System.getProperty(QUARKUS_TEST_GRADLE_WRAPPER_VERSION);
    }

    protected void setupTestCommand() {

    }

    /**
     * Gradle's configuration cache is enabled by default for all tests. This option can be used to disable the
     * configuration test.
     */
    protected void gradleConfigurationCache(boolean configurationCacheEnable) {
        this.configurationCacheEnable = configurationCacheEnable;
    }

    /**
     * Gradle is run by default with {@code --no-watch-fs} to reduce I/O load during tests. Some tests might run into issues
     * with this option.
     */
    protected void gradleNoWatchFs(boolean noWatchFs) {
        this.noWatchFs = noWatchFs;
    }

    /**
     * By default, all tests share the same long-lived Gradle daemon. Over many builds its heap fills up and can end in
     * "the JVM garbage collector is thrashing", which fails the build. Tests that run heavy builds can disable
     * the shared daemon, so that the build runs in a single-use daemon that is discarded afterwards.
     */
    protected void gradleSharedDaemon(boolean useSharedDaemon) {
        this.useSharedDaemon = useSharedDaemon;
    }

    public BuildResult runGradleWrapper(File projectDir, String... args) throws IOException, InterruptedException {
        return runGradleWrapper(false, projectDir, args);
    }

    public BuildResult runGradleWrapper(boolean expectError, File projectDir, String... args)
            throws IOException, InterruptedException {
        return runGradleWrapper(expectError, projectDir, true, args);
    }

    public BuildResult runGradleWrapper(boolean expectError, File projectDir, boolean skipAnalytics, String... args)
            throws IOException, InterruptedException {
        boolean isInCiPipeline = "true".equals(System.getenv("CI"));

        // install a custom version of the wrapper, in case it's configured
        installRequestedWrapper(projectDir);

        setupTestCommand();
        List<String> command = new ArrayList<>();
        command.add(getGradleWrapperCommand(projectDir));
        addSystemProperties(command);

        if (!isInCiPipeline && isDebuggerConnected()) {
            command.add("-Dorg.gradle.debug=true");
        }

        command.add("-Dorg.gradle.console=plain");
        if (skipAnalytics) {
            command.add("-Dquarkus.analytics.disabled=true");
        }
        if (configurationCacheEnable) {
            command.add("--configuration-cache");
        }
        command.add("--stacktrace");
        if (noWatchFs) {
            command.add("--no-watch-fs");
        }
        command.add("--info");
        command.add(useSharedDaemon ? "--daemon" : "--no-daemon");
        command.addAll(Arrays.asList(args));

        File logOutput = new File(projectDir, "command-output.log");

        logCommandLine(command);
        ProcessBuilder pb = new ProcessBuilder()
                .directory(projectDir)
                .command(command)
                .redirectInput(ProcessBuilder.Redirect.INHERIT)
                // Should prevent "fragmented" output (parts of stdout and stderr interleaved)
                .redirectErrorStream(true);
        if (System.getenv("GRADLE_JAVA_HOME") != null) {
            // JAVA_HOME for Gradle explicitly configured.
            pb.environment().put("JAVA_HOME", System.getenv("GRADLE_JAVA_HOME"));
        } else if (System.getenv("JAVA_HOME") == null || System.getenv("JAVA_HOME").isEmpty()) {
            // This helps running the tests in IntelliJ w/o configuring an explicit JAVA_HOME env var.
            pb.environment().put("JAVA_HOME", System.getProperty("java.home"));
        }
        Process p = pb.start();

        Thread outputPuller = new Thread(new LogRedirectAndStopper(p, logOutput, !isInCiPipeline));
        outputPuller.setDaemon(true);
        outputPuller.start();

        boolean done;

        if (!isInCiPipeline && isDebuggerConnected()) {
            p.waitFor();
            done = true;
        } else {
            //long timeout for native tests
            //that may also need to download docker
            done = p.waitFor(10, TimeUnit.MINUTES);
        }

        if (!done) {
            destroyProcess(p);
        }

        outputPuller.interrupt();
        outputPuller.join();

        final BuildResult commandResult = BuildResult.of(logOutput);
        int exitCode = p.exitValue();

        // The test failed, if the Gradle build exits with != 0 and the tests expects no failure, or if the test
        // expects a failure and the exit code is 0.
        if (expectError == (exitCode == 0)) {
            if (isInCiPipeline) {
                // Only print the output, if the test does not expect a failure.
                printCommandOutput(projectDir, command, commandResult, exitCode);
            }

            // Fail hard, if the test does not expect a failure.
            Assertions.fail("Gradle build failed with exit code %d", exitCode);
        }
        return commandResult;
    }

    private static void logCommandLine(List<String> command) {
        System.out.println("$ " + String.join(" ", command));
    }

    private void installRequestedWrapper(File projectDir) {
        String wrapperVersion = getRequestedWrapperVersion();
        if (wrapperVersion == null) {
            // no specific version was configured, the integration-test/gradle one will be used
            return;
        }
        final String defaultWrapper = getGradleWrapperCommand(projectDir);

        final List<String> command = List.of(defaultWrapper, "wrapper", "--gradle-version=" + wrapperVersion);
        logCommandLine(command);

        final ProcessBuilder pb = new ProcessBuilder()
                .directory(projectDir)
                .command(command)
                .redirectInput(ProcessBuilder.Redirect.INHERIT)
                // Should prevent "fragmented" output (parts of stdout and stderr interleaved)
                .redirectErrorStream(true);
        try {
            pb.start().waitFor();
        } catch (Exception e) {
            throw new RuntimeException("Failed to install Gradle wrapper", e);
        }

        assertGradleVersion(projectDir, wrapperVersion);
    }

    private void assertGradleVersion(File projectDir, String expectedGradleVersion) {
        final String wrapper = getGradleWrapperCommand(projectDir);
        final List<String> command = List.of(wrapper, "--version");
        logCommandLine(command);

        File output = new File(projectDir, "gradle-version.log");
        final ProcessBuilder pb = new ProcessBuilder()
                .directory(projectDir)
                .command(command)
                .redirectInput(ProcessBuilder.Redirect.INHERIT)
                // Should prevent "fragmented" output (parts of stdout and stderr interleaved)
                .redirectErrorStream(true)
                .redirectOutput(output);
        try {
            pb.start().waitFor();
        } catch (Exception e) {
            throw new RuntimeException("Failed to install Gradle wrapper", e);
        }

        final String versionOutput;
        try {
            versionOutput = Files.readString(output.toPath());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        System.out.println(versionOutput);
        assertThat(versionOutput).contains("Gradle " + expectedGradleVersion);
    }

    protected void setSystemProperty(String name, String value) {
        if (systemProps == null) {
            systemProps = new HashMap<>();
        }
        systemProps.put(name, value);
    }

    /**
     * Returns Gradle wrapper path for a given project directory.
     * If the project directory contains a wrapper, the project wrapper will be preferred.
     * Otherwise, integration-tests/gradle wrapper will be returned.
     *
     * @param projectDir project directory
     * @return Gradle wrapper path
     */
    private String getGradleWrapperCommand(File projectDir) {
        File wrapper = null;
        if (projectDir != null) {
            wrapper = new File(projectDir, getGradleWrapperName());
        }
        if (wrapper == null || !wrapper.exists()) {
            wrapper = new File(getGradleWrapperName());
        }
        return wrapper.getAbsolutePath();
    }

    private String getGradleWrapperName() {
        if (System.getProperty("os.name").toLowerCase(Locale.ENGLISH).contains("windows")) {
            return GRADLE_WRAPPER_WINDOWS;
        }
        return GRADLE_WRAPPER_UNIX;
    }

    private void addSystemProperties(List<String> args) {
        if (systemProps != null) {
            systemProps.entrySet().stream().map(e -> toPropertyArg(e.getKey(), e.getValue())).forEach(args::add);
        }

        final String mavenRepoLocal = System.getProperty(MAVEN_REPO_LOCAL);
        if (mavenRepoLocal != null) {
            args.add(toPropertyArg(MAVEN_REPO_LOCAL, mavenRepoLocal));
        }
    }

    private static String toPropertyArg(String name, String value) {
        return "-D" + name + "=" + value;
    }

    private void printCommandOutput(File projectDir, List<String> command, BuildResult commandResult, int exitCode) {
        System.err.println(
                "Command: " + String.join(" ", command) + " ran from: " + projectDir.getAbsolutePath()
                        + " failed with exit code: " + exitCode + " and the following output:");
        System.err.println(commandResult.getOutput());
    }

    /**
     * Try to destroy the process normally a few times
     * and resort to forceful destruction if necessary
     */
    private static void destroyProcess(Process wrapperProcess) {
        wrapperProcess.destroy();
        int i = 0;
        while (i++ < 10) {
            try {
                Thread.sleep(500);
            } catch (InterruptedException ignored) {

            }
            if (!wrapperProcess.isAlive()) {
                break;
            }
        }

        if (wrapperProcess.isAlive()) {
            wrapperProcess.destroyForcibly();
        }
    }

    private static boolean isDebuggerConnected() {
        return ManagementFactory.getRuntimeMXBean().getInputArguments().toString().contains("jdwp");
    }

    private record LogRedirectAndStopper(Process process, File targetFile, Boolean forwardToStdOut) implements Runnable {
        @Override
        public void run() {
            try (BufferedReader stdOutReader = process.inputReader();
                    FileWriter fw = new FileWriter(targetFile);
                    BufferedWriter bw = new BufferedWriter(fw)) {
                int errorCount = 0;

                while (!Thread.interrupted()) {
                    String line = stdOutReader.readLine();
                    if (line == null) {
                        break;
                    }

                    bw.write(line);
                    bw.newLine();
                    bw.flush(); // Ensure log is written immediately for real-time reading

                    if (forwardToStdOut) {
                        System.out.println(line);
                    }

                    if (line.contains("Build failure: Build failed due to errors")) {
                        errorCount++;

                        if (errorCount >= 3) {
                            process.destroyForcibly();
                            break;
                        }
                    }
                }
            } catch (IOException ignored) {
                // ignored
            }
        }
    }
}

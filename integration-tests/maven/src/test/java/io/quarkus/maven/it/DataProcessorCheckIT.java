package io.quarkus.maven.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.apache.maven.shared.invoker.MavenInvocationException;
import org.junit.jupiter.api.Test;

import io.quarkus.maven.it.verifier.MavenProcessInvocationResult;
import io.quarkus.maven.it.verifier.RunningInvoker;

/**
 * Checks that modules using {@code quarkus-data-hibernate} compiled with the plain {@code hibernate-processor} fail
 * before the Java compiler runs, since the repositories it generates are not compatible with Quarkus Data.
 */
class DataProcessorCheckIT extends MojoTestBase {

    private static final String PROJECT = "projects/data-processor-check";

    @Test
    void hibernateProcessorIsRejected() throws MavenInvocationException, IOException, InterruptedException {
        final File testDir = initProject(PROJECT, PROJECT + "-hibernate-processor");
        final RunningInvoker running = new RunningInvoker(testDir, false);
        final MavenProcessInvocationResult result = running.execute(
                List.of("clean", "compile", "-Dquarkus.analytics.disabled=true"), Map.of());
        assertThat(result.getProcess().waitFor()).isNotZero();

        final String log = running.log();
        assertThat(log).contains("is compiled with the annotation processor 'org.hibernate.orm:hibernate-processor'")
                .contains("io.quarkus:quarkus-data-processor");
        // it failed before the compiler ran
        assertThat(new File(testDir, "target/classes/org/acme/Hello.class")).doesNotExist();
    }

    @Test
    void quarkusDataProcessorIsAccepted() throws MavenInvocationException, IOException, InterruptedException {
        final File testDir = initProject(PROJECT, PROJECT + "-quarkus-data-processor");
        final RunningInvoker running = new RunningInvoker(testDir, false);
        final MavenProcessInvocationResult result = running.execute(
                List.of("clean", "compile", "-Dquarkus.analytics.disabled=true",
                        "-Dprocessor.group-id=io.quarkus", "-Dprocessor.artifact-id=quarkus-data-processor"),
                Map.of());
        assertThat(result.getProcess().waitFor()).isZero();

        assertThat(new File(testDir, "target/classes/org/acme/Hello.class")).exists();
        // the marker checked by the application build
        assertThat(new File(testDir, "target/classes/META-INF/quarkus-data-processor.marker")).exists();
    }

    @Test
    void otherProcessorIsNotRejected() throws MavenInvocationException, IOException, InterruptedException {
        // not using any Quarkus Data processor is reported when the application is built, not here
        final File testDir = initProject(PROJECT, PROJECT + "-other-processor");
        final RunningInvoker running = new RunningInvoker(testDir, false);
        final MavenProcessInvocationResult result = running.execute(
                List.of("clean", "compile", "-Dquarkus.analytics.disabled=true",
                        "-Dprocessor.group-id=io.quarkus", "-Dprocessor.artifact-id=quarkus-extension-processor"),
                Map.of());
        assertThat(result.getProcess().waitFor()).isZero();
        assertThat(new File(testDir, "target/classes/org/acme/Hello.class")).exists();
    }

    @Test
    void checkCanBeSkipped() throws MavenInvocationException, IOException, InterruptedException {
        final File testDir = initProject(PROJECT, PROJECT + "-skipped");
        final RunningInvoker running = new RunningInvoker(testDir, false);
        final MavenProcessInvocationResult result = running.execute(
                List.of("clean", "compile", "-Dquarkus.analytics.disabled=true",
                        "-Dquarkus.data.hibernate.skip-processor-check=true"),
                Map.of());
        assertThat(result.getProcess().waitFor()).isZero();
        assertThat(new File(testDir, "target/classes/org/acme/Hello.class")).exists();
    }

    @Test
    void processingDisabledWithCompilerArgsIsNotRejected() throws MavenInvocationException, IOException, InterruptedException {
        final File testDir = initProject(PROJECT, PROJECT + "-proc-none-arg");
        final RunningInvoker running = new RunningInvoker(testDir, false);
        final MavenProcessInvocationResult result = running.execute(
                List.of("clean", "compile", "-Dquarkus.analytics.disabled=true", "-Dextra.compiler.arg=-proc:none"),
                Map.of());
        assertThat(result.getProcess().waitFor()).isZero();
        assertThat(new File(testDir, "target/classes/org/acme/Hello.class")).exists();
    }
}

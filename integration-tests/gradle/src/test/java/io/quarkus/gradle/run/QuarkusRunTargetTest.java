package io.quarkus.gradle.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;

import org.junit.jupiter.api.Test;

import io.quarkus.gradle.BuildResult;
import io.quarkus.gradle.QuarkusGradleWrapperTestBase;

public class QuarkusRunTargetTest extends QuarkusGradleWrapperTestBase {

    private static final String MARKER = "quarkus-run-command-mode executed";

    @Test
    public void shouldRunExistingTarget() throws Exception {
        File projectDir = getProjectDir("quarkus-run-command-mode");

        BuildResult result = runGradleWrapper(projectDir, "clean", "quarkusRun", "-Dquarkus.run.target=java");

        assertThat(BuildResult.isSuccessful(result.getTasks().get(":quarkusRun"))).isTrue();
        assertThat(result.getOutput())
                .contains(MARKER)
                .doesNotContain("NullPointerException")
                .doesNotContain("is not found");
    }

    @Test
    public void shouldReportMissingTarget() throws Exception {
        File projectDir = getProjectDir("quarkus-run-command-mode");

        BuildResult result = runGradleWrapper(projectDir, "clean", "quarkusRun", "-Dquarkus.run.target=does-not-exist");

        assertThat(result.getOutput())
                .contains("quarkus.run.target does-not-exist is not found")
                .doesNotContain(MARKER);
    }
}

package io.quarkus.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;

import org.junit.jupiter.api.Test;

public class DeployTaskTest extends QuarkusGradleWrapperTestBase {

    @Test
    public void shouldFailIfDeployerExtensionIsMissing() throws Exception {
        File projectDir = getProjectDir("it-test-basic-project");

        BuildResult result = runGradleWrapper(true, projectDir, "clean", "deploy");

        assertThat(result.getOutput()).contains("Task: deploy requires extensions: quarkus-kubernetes");
        assertThat(BuildResult.isSuccessful(result.getTasks().get(":quarkusBuild"))).isFalse();
    }

    @Test
    public void shouldFailIfDeployTargetIsUnknown() throws Exception {
        File projectDir = getProjectDir("it-test-basic-project");

        BuildResult result = runGradleWrapper(true, projectDir, "clean", "deploy", "-Dquarkus.deploy.target=does-not-exist");

        assertThat(result.getOutput()).contains("Unknown quarkus.deploy.target: does-not-exist");
        assertThat(BuildResult.isSuccessful(result.getTasks().get(":quarkusBuild"))).isFalse();
    }
}

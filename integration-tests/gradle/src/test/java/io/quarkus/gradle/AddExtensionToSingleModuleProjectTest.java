package io.quarkus.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

public class AddExtensionToSingleModuleProjectTest extends QuarkusGradleDevToolsTestBase {

    @Test
    public void testAddAndRemoveExtension() throws IOException, URISyntaxException, InterruptedException {

        final File projectDir = getProjectDir("add-remove-extension-single-module");

        runGradleWrapper(projectDir, ":addExtension", "--extensions=openshift");

        final Path build = projectDir.toPath().resolve("build.gradle");
        assertThat(build).exists();
        assertThat(new String(Files.readAllBytes(build)))
                .contains("implementation 'io.quarkus:quarkus-openshift'")
                .doesNotContain("implementation enforcedPlatform('io.quarkus:quarkus-bom:")
                .doesNotContain("implementation 'io.quarkus:quarkus-bom:");

        runGradleWrapper(projectDir, ":removeExtension", "--extensions=openshift");
        assertThat(new String(Files.readAllBytes(build))).doesNotContain("implementation 'io.quarkus:quarkus-openshift'");

    }

    @Test
    void addDataHibernateProcessor() throws Exception {
        File projectDir = getProjectDir("add-remove-extension-single-module", "annotation-processors");
        Path build = projectDir.toPath().resolve("build.gradle");

        runGradleWrapper(projectDir, ":addExtension", "--extensions=quarkus-data-hibernate");
        runGradleWrapper(projectDir, ":addExtension", "--extensions=quarkus-data-hibernate");

        assertThat(Files.readAllLines(build)).containsOnlyOnce(
                "    implementation 'io.quarkus:quarkus-data-hibernate'",
                "    annotationProcessor enforcedPlatform(\"${quarkusPlatformGroupId}:${quarkusPlatformArtifactId}:${quarkusPlatformVersion}\")",
                "    annotationProcessor 'io.quarkus:quarkus-data-processor'");
    }

    @Test
    public void testAddExtensionAlreadyDeclaredForTests() throws IOException, URISyntaxException, InterruptedException {

        final File projectDir = getProjectDir("add-remove-extension-single-module", "test-scoped");
        final Path build = projectDir.toPath().resolve("build.gradle");
        Files.writeString(build, Files.readString(build).replace(
                "    testImplementation 'io.rest-assured:rest-assured'",
                "    testImplementation 'io.rest-assured:rest-assured'\n    testImplementation 'io.quarkus:quarkus-openshift'"));

        final BuildResult result = runGradleWrapper(projectDir, ":addExtension", "--extensions=openshift");

        assertThat(result.getOutput()).contains("Extension io.quarkus:quarkus-openshift was already installed");
        assertThat(Files.readAllLines(build))
                .doesNotContain("    implementation 'io.quarkus:quarkus-openshift'");
    }

    @Test
    public void testRemoveNonExistentExtension() throws IOException, URISyntaxException, InterruptedException {

        final File projectDir = getProjectDir("add-remove-extension-single-module");

        BuildResult buildResult = runGradleWrapper(projectDir, "clean", "build");
        assertThat(BuildResult.isSuccessful(buildResult.getTasks().get(":test"))).isTrue();

        final Path build = projectDir.toPath().resolve("build.gradle");
        assertThat(build).exists();
        assertThat(new String(Files.readAllBytes(build))).doesNotContain("implementation 'io.quarkus:quarkus-hibernate-orm'");

        runGradleWrapper(projectDir, ":removeExtension", "--extensions=hibernate-orm");

        assertThat(new String(Files.readAllBytes(build))).doesNotContain("implementation 'io.quarkus:quarkus-hibernate-orm'");

    }

}

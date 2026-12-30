package io.quarkus.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;

import org.junit.jupiter.api.Test;

/**
 * Checks that modules using {@code quarkus-data-hibernate} compiled with the plain {@code hibernate-processor} fail
 * before the Java compiler runs, since the repositories it generates are not compatible with Quarkus Data.
 */
public class DataProcessorCheckTest extends QuarkusGradleWrapperTestBase {

    @Test
    public void shouldRejectHibernateProcessor() throws Exception {
        final File projectDir = getProjectDir("data-processor-check");

        final BuildResult result = runGradleWrapper(true, projectDir, "clean", "compileJava");

        assertThat(result.getOutput())
                .contains("with the annotation processor 'org.hibernate.orm:hibernate-processor'")
                .contains("io.quarkus:quarkus-data-processor");
        assertThat(BuildResult.isSuccessful(result.getTasks().get(":compileJava"))).isFalse();
        assertThat(new File(projectDir, "build/classes/java/main/org/acme/Hello.class")).doesNotExist();
    }

    @Test
    public void shouldAcceptQuarkusDataProcessor() throws Exception {
        final File projectDir = getProjectDir("data-processor-check");

        final BuildResult result = runGradleWrapper(projectDir, "clean", "compileJava",
                "-PdataProcessor=io.quarkus:quarkus-data-processor");

        assertThat(BuildResult.isSuccessful(result.getTasks().get(":compileJava"))).isTrue();
        assertThat(new File(projectDir, "build/classes/java/main/META-INF/quarkus-data-processor.marker")).exists();
    }

    @Test
    public void shouldNotRejectOtherProcessor() throws Exception {
        final File projectDir = getProjectDir("data-processor-check");

        // not using any Quarkus Data processor is reported when the application is built, not here
        final BuildResult result = runGradleWrapper(projectDir, "clean", "compileJava",
                "-PdataProcessor=io.quarkus:quarkus-extension-processor");

        assertThat(BuildResult.isSuccessful(result.getTasks().get(":compileJava"))).isTrue();
    }

    @Test
    public void shouldAllowSkippingTheCheck() throws Exception {
        final File projectDir = getProjectDir("data-processor-check");

        final BuildResult result = runGradleWrapper(projectDir, "clean", "compileJava",
                "-Dquarkus.data.hibernate.skip-processor-check=true");

        assertThat(BuildResult.isSuccessful(result.getTasks().get(":compileJava"))).isTrue();
    }

    @Test
    public void markerSurvivesIncrementalCompilation() throws Exception {
        final File projectDir = getProjectDir("data-processor-check");
        final File marker = new File(projectDir, "build/classes/java/main/META-INF/quarkus-data-processor.marker");

        runGradleWrapper(projectDir, "clean", "compileJava", "-PdataProcessor=io.quarkus:quarkus-data-processor");
        assertThat(marker).exists();

        // change a single file, so that Gradle recompiles incrementally
        final java.nio.file.Path other = new File(projectDir, "src/main/java/org/acme/Other.java").toPath();
        java.nio.file.Files.writeString(other, "package org.acme;\n\npublic class Other {\n    int a;\n}\n");
        runGradleWrapper(projectDir, "compileJava", "-PdataProcessor=io.quarkus:quarkus-data-processor");
        java.nio.file.Files.writeString(other, "package org.acme;\n\npublic class Other {\n    int a;\n    int b;\n}\n");
        runGradleWrapper(projectDir, "compileJava", "-PdataProcessor=io.quarkus:quarkus-data-processor");

        assertThat(marker).exists();
    }
}

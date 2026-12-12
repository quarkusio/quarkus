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
}

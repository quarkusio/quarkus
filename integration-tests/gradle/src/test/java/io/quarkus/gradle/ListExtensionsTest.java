package io.quarkus.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

public class ListExtensionsTest extends QuarkusGradleDevToolsTestBase {

    @Test
    public void testListExtensionsWork() throws IOException, URISyntaxException, InterruptedException {

        final File projectDir = getProjectDir("list-extension-single-module");
        runGradleWrapper(projectDir, ":listExtensions");

        List<String> outputLogLines = listExtensions(projectDir, ":listExtension");

        assertThat(outputLogLines).anyMatch(line -> line.contains("quarkus-resteasy"));
        assertThat(outputLogLines).anyMatch(line -> line.contains("quarkus-vertx"));
    }

    @Test
    public void testListInstalledExtensionsIncludesTestScopedExtensions()
            throws IOException, URISyntaxException, InterruptedException {

        final File projectDir = getProjectDir("list-extension-single-module", "test-scoped");
        final Path build = projectDir.toPath().resolve("build.gradle");
        Files.writeString(build, Files.readString(build).replace(
                "    testImplementation 'io.rest-assured:rest-assured'",
                "    testImplementation 'io.rest-assured:rest-assured'\n    testImplementation 'io.quarkus:quarkus-openshift'"));

        final BuildResult result = runGradleWrapper(projectDir, ":listExtensions", "--installed");

        assertThat(result.getOutput())
                .contains("quarkus-resteasy")
                .contains("quarkus-openshift");
    }

    private List<String> listExtensions(File projectDir, String... args) throws IOException, InterruptedException {

        File outputLog = new File(projectDir, "command-output.log");

        return Files.readAllLines(outputLog.toPath());
    }

}
package io.quarkus.container.image.openshift.deployment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ApplyDockerfileToBuildConfigDecoratorTest {

    @TempDir
    Path dir;

    @Test
    void acceptsLowercaseFromInstruction() throws IOException {
        Path dockerfile = Files.writeString(dir.resolve("Dockerfile"),
                "# base image\nfrom registry.access.redhat.com/ubi9/ubi-minimal\n");

        assertThatCode(() -> new ApplyDockerfileToBuildConfigDecorator("app", dockerfile))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsDockerfileWithoutFromInstruction() throws IOException {
        Path dockerfile = Files.writeString(dir.resolve("Dockerfile"), "# FROM in a comment\nRUN true\n");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ApplyDockerfileToBuildConfigDecorator("app", dockerfile))
                .withMessageContaining("does not contain a FROM directive");
    }
}

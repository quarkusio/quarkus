package io.quarkus.deployment.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArtifactInfoUtilTest {

    @TempDir
    Path dir;

    @Test
    void groupIdAndArtifactIdReturnsNullWithoutArtifactId() throws IOException {
        Files.writeString(dir.resolve("pom.properties"), "groupId=org.acme\nversion=1.0\n");

        assertThat(ArtifactInfoUtil.groupIdAndArtifactId(dir)).isNull();
    }
}

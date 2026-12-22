package io.quarkus.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;

/**
 * A model library generates the gRPC classes with the protobuf Gradle plugin and ships the descriptor set of its protos
 * with their comments; the reflection service of the Quarkus application depending on it serves these comments.
 */
public class GrpcMultiModuleProtoLibraryBuildTest extends QuarkusGradleWrapperTestBase {

    @Test
    public void testReflectionServesTheCommentsOfTheModelLibrary() throws Exception {
        final File projectDir = getProjectDir("grpc-multi-module-proto-library");

        // the application's tests check the reflection service in test mode, where the library is a classes directory
        final BuildResult build = runGradleWrapper(projectDir, "clean", ":application:test", ":application:quarkusBuild");
        assertThat(BuildResult.isSuccessful(build.getTasks().get(":application:test"))).isTrue();
        assertThat(BuildResult.isSuccessful(build.getTasks().get(":application:quarkusBuild"))).isTrue();

        final Path modelJar = projectDir.toPath().resolve("application").resolve("build").resolve("quarkus-app")
                .resolve("lib").resolve("main").resolve("org.acme.model-1.0.0-SNAPSHOT.jar");
        try (ZipFile jar = new ZipFile(modelJar.toFile())) {
            assertThat(jar.getEntry("META-INF/grpc/descriptor_set.dsc")).isNotNull();
        }

        // the build step kept the library's set, checked against its generated classes
        final Path generated = projectDir.toPath().resolve("application").resolve("build").resolve("quarkus-app")
                .resolve("quarkus").resolve("generated-bytecode.jar");
        try (ZipFile jar = new ZipFile(generated.toFile())) {
            assertThat(jar.getEntry("META-INF/quarkus-grpc-reflection/descriptor_set.dsc")).isNotNull();
        }
    }
}

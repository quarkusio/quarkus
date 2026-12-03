package io.quarkus.deployment.runnerjar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Properties;
import java.util.Set;

import io.quarkus.bootstrap.app.AugmentAction;
import io.quarkus.bootstrap.resolver.TsArtifact;

public class FastJarDependencyPermissionsTest extends BootstrapFromOriginalJarTestBase {

    @Override
    protected TsArtifact composeApplication() {
        return TsArtifact.jar("app")
                .addManagedDependency(platformDescriptor())
                .addManagedDependency(platformProperties())
                .addDependency(TsArtifact.jar("jar-dep"));
    }

    @Override
    protected Properties buildSystemProperties() {
        var props = new Properties();
        props.setProperty("quarkus.package.jar.type", "fast-jar");
        return props;
    }

    @Override
    protected void testAugmentResult(AugmentAction augmentAction) throws Exception {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));

        Path mainLib = augmentAction.createProductionApplication().getJar().getLibraryDir().resolve("main");
        Path dependencyJar = mainLib.resolve("io.quarkus.bootstrap.test.jar-dep-1.jar");
        assertThat(dependencyJar).exists();

        Path reference = Files.createFile(mainLib.resolve("reference"));
        Set<PosixFilePermission> expectedPermissions = Files.getPosixFilePermissions(reference);
        Files.delete(reference);

        assertThat(Files.getPosixFilePermissions(dependencyJar)).isEqualTo(expectedPermissions);
    }
}
